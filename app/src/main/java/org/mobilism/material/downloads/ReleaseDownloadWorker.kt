package org.mobilism.material.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.text.format.Formatter
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.mobilism.material.R
import org.mobilism.material.data.AppHttp
import org.mobilism.material.data.AppLibraryStore
import org.mobilism.material.data.KeystoreText
import org.mobilism.material.MobilismApplication
import org.mobilism.material.data.PremiumDownloadAccess
import org.mobilism.material.data.Release
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.LibraryJson
import org.mobilism.material.data.ReleaseTitle
import org.mobilism.material.data.ReleaseTitles
import org.mobilism.material.data.retryAfterMillis
import org.mobilism.material.ui.forumBrowserIntent

internal fun ReleaseTitle.downloadNotificationTitle(fallback: String, savedName: String? = null): String {
    // Older queued downloads may already have a section-specific name.
    if (!savedName.isNullOrBlank() && savedName != name) return savedName
    if (name.isBlank()) return fallback
    val displayName = name.take(120)
    val displayVersion = version.orEmpty().take(80)
    return if (displayVersion.isBlank()) displayName else "$displayName v$displayVersion"
}

private fun Context.downloadPermission(): suspend (String, String) -> Boolean {
    val services = applicationContext as? MobilismApplication
    return services?.debrid?.let { it::permitsDownload } ?: PremiumDownloadAccess(this)::permits
}

internal object ReleaseDownloads {
    const val TAG = "release-download"
    val links = KeystoreText("mobilism-release-downloads-v1")
    val transferSlot = Mutex()
    private val queueLock = Mutex()
    private val completed = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val completions = completed.asSharedFlow()

    suspend fun enqueueUpdates(context: Context, releases: List<Release>, owner: String, folder: String, extract: Boolean) = withContext(Dispatchers.IO) {
        queueLock.withLock {
            val manager = WorkManager.getInstance(context)
            val ownerTag = FollowedUpdateDownloads.accountTag(owner)
            val existing = FollowedUpdateDownloads.byRelease(manager.getWorkInfosByTagFlow(ownerTag).first())
            if (existing.values.any(FollowedUpdateDownloads::activeBatch)) return@withLock null
            val encryptedOwner = links.encrypt(owner)
            val attempt = FollowedUpdateDownloads.attemptTag()
            val requests = releases.distinctBy { it.id }.filter { FollowedUpdateDownloads.eligible(existing[it.id]) }.map { release ->
                val title = ReleaseTitles.parse(release.title, release.section)
                OneTimeWorkRequestBuilder<ReleaseDownloadWorker>()
                    .addTag(TAG).addTag(ownerTag).addTag(FollowedUpdateDownloads.BATCH).addTag(attempt).addTag(FollowedUpdateDownloads.topicTag(release.id))
                    .setInputData(workDataOf(FollowedUpdateDownloads.RELEASE_ID to release.id, "owner" to encryptedOwner,
                        "folder" to folder, "extract" to extract, "title" to release.title.take(120),
                        "notificationTitle" to title.downloadNotificationTitle(context.getString(R.string.download_title))))
                    .build()
            }
            // A WorkManager chain would cancel later releases after a failure.
            if (requests.isEmpty()) return@withLock null
            manager.enqueue(requests).await()
            attempt
        }
    }

    fun announceCompletion(context: Context, title: String) {
        val message = context.getString(R.string.download_completed_title, title)
        if (completed.subscriptionCount.value == 0 || !completed.tryEmit(message)) {
            showDownloadToast(context, message)
        }
    }

    suspend fun enqueue(context: Context, original: String, release: Release, folder: String, extract: Boolean,
        owner: String, directLink: suspend () -> String): Boolean = withContext(Dispatchers.IO) {
        queueLock.withLock {
            val permits = context.downloadPermission()
            if (!permits(owner, original)) throw DownloadProblem(context.getString(R.string.download_premium_required))
            val manager = WorkManager.getInstance(context)
            val ownerTag = FollowedUpdateDownloads.accountTag(owner)
            val topicTag = FollowedUpdateDownloads.topicTag(release.id)
            if (manager.getWorkInfosByTagFlow(topicTag).first().any {
                ownerTag in it.tags && FollowedUpdateDownloads.BATCH in it.tags && !it.state.isFinished
            }) return@withLock false
            val digest = MessageDigest.getInstance("SHA-256").digest(original.toByteArray())
            val key = TAG + digest.joinToString("") { "%02x".format(it) }
            if (manager.getWorkInfosForUniqueWorkFlow(key).first().any { !it.state.isFinished }) return@withLock false
            ReleaseFolder(context, Uri.parse(folder)).requireWritable()
            val url = directLink()
            if (!permits(owner, original)) throw DownloadProblem(context.getString(R.string.download_premium_required))
            val parsed = url.toHttpUrlOrNull()
            if (parsed == null || !parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty())
                throw DownloadProblem(context.getString(R.string.download_link_needs_browser))
            val title = ReleaseTitles.parse(release.title, release.section)
            val input = workDataOf("link" to links.encrypt(url), "owner" to links.encrypt(owner),
                "original" to links.encrypt(original), "folder" to folder, "extract" to extract,
                "title" to release.title.take(120), "notificationTitle" to title.downloadNotificationTitle(context.getString(R.string.download_title)))
            // Large release records can exceed WorkManager's input limit. History also stores the release by ID.
            val metadata = if (release.section == ContentSection.Apps) try {
                androidx.work.Data.Builder().putAll(input).putString("libraryRelease", LibraryJson.encodeRelease(release)).build()
            } catch (_: IllegalStateException) { input } else input
            val request = OneTimeWorkRequestBuilder<ReleaseDownloadWorker>()
                .addTag(TAG).addTag(ownerTag).addTag(topicTag)
                .setInputData(metadata)
                .build()
            manager.enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, request).await()
            true
        }
    }
}

class ReleaseDownloadWorker internal constructor(context: Context, params: WorkerParameters, private val http: OkHttpClient,
    private val library: AppLibraryStore? = (context.applicationContext as? MobilismApplication)?.library,
    private val resolveUpdate: suspend (Long, String, String) -> FollowedUpdateDownloads.Resolved = { id, owner, folder ->
        FollowedUpdateDownloads.resolve(context.applicationContext as MobilismApplication, id, owner, folder)
    }) :
    CoroutineWorker(context, params) {
    constructor(context: Context, params: WorkerParameters) : this(context, params, releaseFileClient(context))
    private val releaseTitle get() = inputData.getString("title").orEmpty()
    private val notificationTitle by lazy {
        inputData.getString("notificationTitle")
            ?: ReleaseTitles.parse(releaseTitle).downloadNotificationTitle(applicationContext.getString(R.string.download_title),
                inputData.getString("releaseName"))
    }
    private val notificationId = id.hashCode() or 1
    private val journal = context.getSharedPreferences("release-download-outputs", Context.MODE_PRIVATE)
    private val created = mutableListOf<Uri>()
    private var lastUpdate = 0L

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val stage = File(applicationContext.cacheDir, "release-$id.part")
        try {
            if (ReleaseDownloads.transferSlot.isLocked) {
                setForeground(notification(applicationContext.getString(R.string.download_queued), -1))
            }
            ReleaseDownloads.transferSlot.withLock {
                // A stopped worker can be redelivered. Never repeat the host request automatically.
                rollback()
                if (runAttemptCount > 0) throw DownloadProblem(applicationContext.getString(R.string.download_interrupted))
                val owner = inputData.getString("owner")?.let(ReleaseDownloads.links::decrypt).orEmpty()
                val folderUri = requireNotNull(inputData.getString("folder"))
                val tree = Uri.parse(folderUri)
                val folder = ReleaseFolder(applicationContext, tree)
                folder.requireWritable()
                val updateId = inputData.getLong(FollowedUpdateDownloads.RELEASE_ID, 0)
                val update = if (updateId > 0L) {
                    setForeground(notification(applicationContext.getString(R.string.batch_resolving), -1))
                    resolveUpdate(updateId, owner, folderUri)
                } else null
                val original = update?.original ?: inputData.getString("original")?.let(ReleaseDownloads.links::decrypt).orEmpty()
                val permits = applicationContext.downloadPermission()
                suspend fun requireAccount() {
                    if (!permits(owner, original)) throw DownloadProblem(applicationContext.getString(R.string.download_premium_required))
                }
                requireAccount()
                setForeground(notification(applicationContext.getString(R.string.download_downloading), -1))
                val url = update?.direct ?: ReleaseDownloads.links.decrypt(requireNotNull(inputData.getString("link")))
                val parsed = url.toHttpUrlOrNull()
                if (parsed == null || !parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty())
                    throw DownloadProblem(applicationContext.getString(R.string.download_link_needs_browser))
                val name = fetch(url, stage)
                requireAccount()
                setForeground(notification(applicationContext.getString(R.string.download_saving), -1))
                val job = currentCoroutineContext().job
                fun save(filename: String, input: InputStream) {
                    job.ensureActive()
                    val uri = folder.create(filename)
                    created += uri
                    check(journal.edit().putStringSet(id.toString(), created.map { it.toString() }.toSet()).commit())
                    val output = applicationContext.contentResolver.openOutputStream(uri, "w")
                        ?: throw DownloadProblem(applicationContext.getString(R.string.download_write_failed))
                    output.use { copy(input, it, job) }
                }
                val message = try {
                    ReleaseFiles.publish(stage, name, inputData.getBoolean("extract", true), { job.ensureActive() }, ::save)
                    if (created.size == 1) applicationContext.getString(R.string.download_saved)
                    else applicationContext.resources.getQuantityString(R.plurals.download_extracted_files, created.size, created.size)
                } catch (failure: UnreadableArchive) {
                    job.ensureActive()
                    if (!rollback()) throw DownloadProblem(applicationContext.getString(R.string.download_cleanup_failed))
                    stage.inputStream().use { save(failure.archiveName, it) }
                    applicationContext.getString(R.string.download_saved_original_archive)
                }
                job.ensureActive()
                val target = created.singleOrNull() ?: folder.root
                val displayName = if (created.size == 1) runCatching {
                    applicationContext.contentResolver.query(target, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()?.take(180) else null
                val result = workDataOf("status" to message, "file" to target.toString(),
                    "name" to displayName, "multiple" to (created.size > 1))
                check(journal.edit().remove(id.toString()).commit())
                created.clear()
                val release = update?.release ?: inputData.getString("libraryRelease")?.let(LibraryJson::decodeRelease)
                (release?.id ?: FollowedUpdateDownloads.topicId(tags))?.let { releaseId ->
                    library?.completedDownload(releaseId, release)
                }
                notifyResult(message, target, tree)
                Result.success(result)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Closing a cancelled HTTP stream can surface as an IOException.
            currentCoroutineContext().ensureActive()
            if (isStopped) throw CancellationException("Download stopped")
            val message = when (error) {
                is ArchiveProblem -> applicationContext.getString(error.reason)
                is DownloadProblem -> error.message ?: applicationContext.getString(R.string.download_failed)
                is SecurityException -> applicationContext.getString(R.string.download_folder_access_lost)
                is java.util.zip.ZipException -> applicationContext.getString(R.string.download_zip_invalid)
                else -> applicationContext.getString(R.string.download_retry)
            }
            notifyResult(message)
            Result.failure(workDataOf("status" to message))
        } finally {
            rollback()
            stage.delete()
        }
    }

    private fun rollback(): Boolean {
        val pending = journal.getStringSet(id.toString(), emptySet()).orEmpty().map(Uri::parse) + created
        val remaining = pending.distinct().filterNot { uri ->
            try { DocumentsContract.deleteDocument(applicationContext.contentResolver, uri) }
            catch (_: java.io.FileNotFoundException) { true }
            catch (_: Exception) { false }
        }
        if (pending.isNotEmpty()) {
            val edit = journal.edit()
            if (remaining.isEmpty()) edit.remove(id.toString())
            else edit.putStringSet(id.toString(), remaining.map { it.toString() }.toSet())
            edit.apply()
        }
        created.clear()
        return remaining.isEmpty()
    }

    private suspend fun fetch(url: String, stage: File): String = coroutineScope {
        val call = http.newCall(Request.Builder().url(url).build())
        val transfer = async(Dispatchers.IO) {
            val job = currentCoroutineContext().job
            call.execute().use { response ->
                if (response.code != 200) throw DownloadProblem(applicationContext.getString(R.string.download_http_error, response.code))
                val body = response.body ?: throw DownloadProblem(applicationContext.getString(R.string.download_empty_file))
                val mime = body.contentType()?.let { it.type + "/" + it.subtype }
                val name = ReleaseFiles.name(response.request.url.toString(), response.header("Content-Disposition"), mime, releaseTitle)
                val source = body.source()
                val preview = source.peek().readByteArray(if (source.request(256)) 256L else source.buffer.size)
                    .toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\n', '\r')
                if (mime == "text/html" || mime == "application/xhtml+xml" || preview.startsWith("<!doctype html", true)
                    || preview.startsWith("<html", true))
                    throw DownloadProblem(applicationContext.getString(R.string.download_host_webpage))
                val expected = body.contentLength()
                val bytes = stage.outputStream().use { out -> copy(body.byteStream(), out, job) { n ->
                    transferProgress(n, expected)
                } }
                if (bytes == 0L || (expected >= 0 && bytes != expected)) throw DownloadProblem(applicationContext.getString(R.string.download_incomplete))
                name
            }
        }
        try { transfer.await() } finally { call.cancel() }
    }

    private fun copy(input: InputStream, output: OutputStream, job: Job, progress: (Long) -> Unit = {}): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            job.ensureActive()
            val size = input.read(buffer)
            if (size < 0) return total
            output.write(buffer, 0, size)
            total += size
            progress(total)
        }
    }

    private fun transferProgress(bytes: Long, expected: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastUpdate < 1000) return
        lastUpdate = now
        val context = applicationContext
        val received = Formatter.formatShortFileSize(context, bytes)
        val percent = if (expected > 0) (bytes.toDouble() * 100 / expected).toInt().coerceIn(0, 100) else -1
        val text = if (percent >= 0) context.getString(R.string.download_transfer_progress, percent, received,
            Formatter.formatShortFileSize(context, expected)) else context.getString(R.string.download_transferred, received)
        setForegroundAsync(notification(text, percent))
    }

    private fun notificationBuilder(): NotificationCompat.Builder {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(ReleaseDownloads.TAG, context.getString(R.string.download_channel), NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(context, ReleaseDownloads.TAG).setSmallIcon(R.drawable.ic_app_update)
            .setContentTitle(notificationTitle)
    }

    private fun notification(text: String, percent: Int): ForegroundInfo {
        val notification = notificationBuilder()
            .setContentText(text)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, applicationContext.getString(android.R.string.cancel), WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(notificationId, notification)
    }

    private fun notifyResult(message: String, target: Uri? = null, folderTree: Uri? = null) {
        val context = applicationContext
        if (target == null) showDownloadToast(context, context.getString(R.string.download_named_failure, notificationTitle, message), long = true)
        else ReleaseDownloads.announceCompletion(context, notificationTitle)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        runCatching {
            val result = notificationBuilder().setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message)).setAutoCancel(true)
                .setSubText(context.getString(if (target == null) R.string.download_failed else R.string.download_complete))
            val destination = target?.let { savedReleaseIntent(context, it) } ?: inputData.getString("original")
                ?.let(ReleaseDownloads.links::decrypt)?.let(::forumBrowserIntent)
            if (destination != null) {
                result.setContentIntent(PendingIntent.getActivity(context, notificationId, destination,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            if (folderTree != null) {
                val openFolder = PendingIntent.getActivity(context, notificationId xor 1, downloadFolderIntent(context, folderTree),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                result.addAction(0, context.getString(R.string.download_open_folder), openFolder)
            }
            context.getSystemService(NotificationManager::class.java).notify("release-result", notificationId, result.build())
        }
    }

}

internal fun showDownloadToast(context: Context, message: String, long: Boolean = false) {
    val app = context.applicationContext
    ContextCompat.getMainExecutor(app).execute {
        Toast.makeText(app, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }
}

internal fun savedReleaseIntent(context: Context, uri: Uri): Intent =
    Intent(Intent.ACTION_VIEW).setDataAndType(uri, context.contentResolver.getType(uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

internal fun downloadFolderIntent(context: Context, tree: Uri): Intent {
    val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
        .apply { clipData = ClipData.newRawUri(null, tree) }
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
    if (view.resolveActivity(context.packageManager) != null) return view
    return Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        .putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder)
}

internal fun releaseFileClient(context: Context): OkHttpClient {
    val cooldowns = context.getSharedPreferences("release-host-cooldowns", Context.MODE_PRIVATE)
    return AppHttp.builder().retryOnConnectionFailure(false).followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val host = request.url.host
            val now = System.currentTimeMillis()
            if (cooldowns.getLong(host, 0L) > now) throw DownloadProblem(context.getString(R.string.download_host_wait))
            val response = chain.proceed(request)
            if (response.code >= 400) {
                val delay = retryAfterMillis(response.header("Retry-After"), now)
                if (delay > 0) {
                    val edit = cooldowns.edit()
                    cooldowns.all.filterValues { it is Long && it <= now }.keys.forEach(edit::remove)
                    edit.putLong(host, now + delay.coerceAtMost(Long.MAX_VALUE - now)).apply()
                }
                response.close()
                if (response.code == 404 || response.code == 410)
                    throw DownloadProblem(context.getString(R.string.download_direct_unavailable))
                throw DownloadProblem(context.getString(R.string.download_http_retry, response.code))
            }
            response
        }.build()
}
