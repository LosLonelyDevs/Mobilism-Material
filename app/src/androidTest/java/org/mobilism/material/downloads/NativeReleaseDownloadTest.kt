package org.mobilism.material.downloads

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.work.*
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mobilism.material.R
import org.mobilism.material.data.DebridState
import org.mobilism.material.data.DebridRepository
import org.mobilism.material.data.AuthState
import org.mobilism.material.data.DefaultMobilismRepository
import org.mobilism.material.data.DebridProvider
import org.mobilism.material.data.Release
import org.mobilism.material.data.AppLibraryStore
import org.mobilism.material.data.ContentSection
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.settings.DownloadPreferencesStore
import org.mobilism.material.ui.DownloadCompletionHost
import org.mobilism.material.ui.ReleaseScreen
import org.mobilism.material.ui.ReleaseState
import org.mobilism.material.ui.DownloadSettingsScreen
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

@RunWith(AndroidJUnit4::class)
class NativeReleaseDownloadTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun downloadAllStaysDisabledWhileAnotherUpdateIsQueued() {
        val context = compose.activity
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val manager = WorkManager.getInstance(context)
        val owner = "Batch button fixture"
        val queued = OneTimeWorkRequestBuilder<ReleaseDownloadWorker>()
            .addTag(FollowedUpdateDownloads.accountTag(owner)).addTag(FollowedUpdateDownloads.BATCH)
            .addTag(FollowedUpdateDownloads.topicTag(10)).setInitialDelay(1, TimeUnit.DAYS).build()
        manager.enqueue(queued).result.get()
        try {
            val prefs = org.mobilism.material.settings.DownloadPreferences(internalDownloads = true, downloadFolder = "fixture")
            val other = Release(11, "Other app v2", "", null, 0, 0, 0)
            compose.setContent { MobilismTheme(reduceMotion = true) {
                org.mobilism.material.ui.BatchDownloadControls(listOf(other), owner, prefs) {}
            } }
            compose.waitUntil(10_000) { compose.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate),
                useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Download all").assertIsNotEnabled()
            manager.cancelWorkById(queued.id).result.get()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Download all") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        } finally {
            manager.cancelWorkById(queued.id).result.get()
        }
    }

    @Test fun selectedFolderReceivesRawApkAndFlatZipWithOneRequestPerTap() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val folderName = "MaterialTest-" + UUID.randomUUID()
        device.executeShellCommand("mkdir -p /sdcard/Documents/$folderName")
        val tree = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Documents/$folderName")
        val context = compose.activity
        val needsPermission = Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) context.getSharedPreferences("release-download-notifications", Context.MODE_PRIVATE)
            .edit().remove("requested").commit()
        val notifications = context.getSystemService(NotificationManager::class.java)
        val preferencesContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("fixture-$name", mode)
        }
        val store = DownloadPreferencesStore(preferencesContext)
        val args = InstrumentationRegistry.getArguments()
        val reduceMotion = args.getString("downloadMotion") != "full"
        val forumUser = AuthState.SignedIn("Fixture")
        val accountClient = OkHttpClient.Builder().addInterceptor { chain ->
            val payload = when {
                chain.request().url.encodedPath.endsWith("/auth/login") -> """{"access_token":"fixture-session"}"""
                chain.request().url.host == "mblservices.org" ->
                    """<form name="transload"><input name="link"/><input name="premium_acc"/></form>"""
                chain.request().url.encodedPath.endsWith("/filehosts.xml") ->
                    """<supported-filehosts><host url="files.example"/></supported-filehosts>"""
                else -> error("Unexpected fixture request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body(payload.toResponseBody()).build()
        }.build()
        val forum = DefaultMobilismRepository(context, client = accountClient)
        val repository = DebridRepository(context, accountClient)
        runBlocking {
            forum.signIn(forumUser.username, "fixture")
            repository.connectMobilism("SeparatePremiumLogin", "fixture-premium")
        }
        fun capture(name: String) {
            if (args.getString("downloadScreenshots") == "true") {
                compose.waitForIdle()
                val bitmap = instrumentation.uiAutomation.takeScreenshot()
                java.io.File(context.cacheDir, "download-$name.png").outputStream().use {
                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                bitmap.recycle()
            }
        }
        preferencesContext.getSharedPreferences("release-host-cooldowns", Context.MODE_PRIVATE).edit().clear().commit()
        store.useInternal(tree.toString())
        store.useBrowser()
        store.extractZips(true)
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        var hostFailure: java.io.IOException? = null
        val client = releaseFileClient(preferencesContext).newBuilder()
            .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
            .eventListener(object : okhttp3.EventListener() {
                override fun callFailed(call: okhttp3.Call, ioe: java.io.IOException) { hostFailure = ioe }
            }).build()
        val library = AppLibraryStore(preferencesContext)
        val broken = Release(901, "Broken Reader v2", "", null, 0, 0, 0,
            section = ContentSection.Apps, storePackage = "org.fixture.broken")
        val working = broken.copy(id = 902, title = "Working Reader v2", storePackage = "org.fixture.working")
        library.watch(broken.copy(id = 801, title = "Broken Reader v1"), true)
        library.watch(working.copy(id = 802, title = "Working Reader v1"), true)
        lateinit var resolvedBatchUrl: String
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                if (workerClassName == ReleaseDownloadWorker::class.java.name) ReleaseDownloadWorker(appContext, workerParameters, client, library) { id, _, _ ->
                    if (id == broken.id) throw DownloadProblem(context.getString(R.string.batch_resolve_failed))
                    check(id == working.id)
                    FollowedUpdateDownloads.Resolved(working, "https://files.example/batch.apk", resolvedBatchUrl)
                } else null
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setWorkerFactory(factory).build(),
            WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS)
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            server.start()
            val apk = zip("AndroidManifest.xml" to "fixture".toByteArray(), "classes.dex" to ByteArray(400_000))
            val archive = zip("nested/Reader.apk" to apk, "notes.txt" to "notes".toByteArray())
            val direct = "https://files.example/release.apk"
            val wrapped = "https://files.example/release.zip"
            val cancel = "https://files.example/cancel.apk"
            val unavailable = "https://files.example/unavailable.apk"
            val landingPage = "https://files.example/landing.apk"
            val html = "<b>Download Instructions:</b><br>" + listOf(direct, wrapped, cancel, unavailable, landingPage)
                .joinToString("<br>") { "<a href='$it'>File</a>" }
            val release = Release(81, "Pocket Reader v1.2.3 [Premium]", "Fixture", null, 0, 0, 0,
                contentHtml = html, section = ContentSection.Apps, storePackage = "org.fixture.reader")
            library.watch(release.copy(id = 80, title = "Pocket Reader v1.0 [Premium]"), true)
            var settings by mutableStateOf(true)
            var batch by mutableStateOf(false)
            var openedFailure by mutableLongStateOf(0L)
            compose.setContent { MobilismTheme(reduceMotion = reduceMotion) {
                DownloadCompletionHost {
                    val prefs by store.state.collectAsState()
                    val debrid by repository.state.collectAsState()
                    if (batch) org.mobilism.material.ui.BatchDownloadControls(listOf(broken, working), forumUser.username, prefs) { openedFailure = it }
                    else if (settings) DownloadSettingsScreen(prefs, store, repository, onBack = {}, auth = forumUser)
                    else ReleaseScreen(ReleaseState(release, busy = false), debrid, prefs, onBack = {}, onRetry = {}, auth = forumUser,
                        onResolveDownload = { server.url(requireNotNull(Uri.parse(it).path)).toString() },
                        onMoreComments = {}, watched = false, downloaded = false, onWatch = {}, onDownloaded = {},
                        onLike = {}, onActionMessageShown = {})
                }
            } }
            try {
                compose.onNodeWithText("Internal downloader").assertHeightIsAtLeast(48.dp).performClick()
                assertNotNull(device.wait(Until.findObject(By.text(folderName)), 10_000))
                repeat(4) {
                    if (device.currentPackageName?.endsWith(".documentsui") == true) {
                        device.pressBack()
                        device.waitForIdle()
                    }
                }
                assertTrue(device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 10_000))
                compose.onNodeWithText("Internal downloader").assertIsOff()
                compose.onNodeWithText("Internal downloader").performClick()
                assertNotNull("Picker opened in the fixture folder", device.wait(Until.findObject(By.text(folderName)), 10_000))
                device.waitForIdle()
                button(device, "Use this folder")
                val allow = By.text(Pattern.compile("Allow", Pattern.CASE_INSENSITIVE))
                try {
                    compose.waitUntil(15_000) {
                        device.findObject(allow)?.let { it.click(); device.waitForIdle() }
                        store.state.value.internalDownloads
                    }
                } catch (failure: Throwable) {
                    val snapshot = ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
                    val labels = Regex("text=\"([^\"]+)\"").findAll(snapshot).map { it.groupValues[1] }.joinToString()
                    throw AssertionError("Folder selection ended on $labels", failure)
                }
                assertEquals(tree.toString(), DownloadPreferencesStore(preferencesContext).state.value.downloadFolder)
                if (Build.VERSION.SDK_INT >= 33 && needsPermission) {
                    val allowNotifications = By.res(Pattern.compile(".*:id/permission_allow_button"))
                    compose.waitUntil(15_000) {
                        device.findObject(allowNotifications)?.click()
                        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    }
                }
                compose.onNodeWithText("Release downloads").assertDoesNotExist()
                capture("settings")
                compose.runOnIdle { settings = false }
                var previousResults = emptySet<String>()
                fun tap(url: String) {
                    previousResults = notifications.activeNotifications.map { it.key }.toSet()
                    compose.onNodeWithTag("open-downloads").performClick()
                    compose.onNode(hasTestTag("download:$url") and hasAnyAncestor(hasTestTag("release-downloads-sheet")))
                        .performScrollTo().performClick()
                    compose.waitUntil(15_000) { compose.onAllNodesWithTag("release-downloads-sheet").fetchSemanticsNodes().isEmpty() }
                    compose.onNodeWithText("Release downloads").assertDoesNotExist()
                }
                fun resultContaining(text: String): Notification {
                    fun match() = notifications.activeNotifications.firstOrNull {
                        it.key !in previousResults && it.tag == "release-result"
                    }?.notification
                    compose.waitUntil(20_000) { match() != null }
                    val notification = requireNotNull(match())
                    assertEquals("Pocket Reader v1.2.3", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
                    val actual = notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
                    assertTrue("Expected '$text' in '$actual' (fixture host: $hostFailure)", actual.contains(text))
                    return notification
                }
                server.enqueue(MockResponse().setHeader("Content-Type", "application/octet-stream")
                    .setHeader("Content-Disposition", "attachment; filename=\"Reader.apk\"").setBody(Buffer().write(apk)))
                tap(direct)
                fun checkCompletedActions(text: String) {
                    val notification = resultContaining(text)
                    assertNotNull(notification.contentIntent)
                    val folderAction = notification.actions.single { it.title.toString() == context.getString(R.string.download_open_folder) }
                    assertNotNull(folderAction.actionIntent)
                    assertNotEquals(notification.contentIntent, folderAction.actionIntent)
                }
                checkCompletedActions("Saved to your folder")
                val completed = "Download complete · Pocket Reader v1.2.3"
                compose.onNodeWithText(completed).assertIsDisplayed()
                capture("saved")
                compose.waitUntil(12_000) { compose.onAllNodesWithText(completed).fetchSemanticsNodes().isEmpty() }
                server.enqueue(MockResponse().setBody(Buffer().write(archive)))
                tap(wrapped)
                checkCompletedActions("Extracted 2 files")
                compose.onNodeWithText(completed).assertIsDisplayed()
                val resolver = context.contentResolver
                val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                val folderIntent = downloadFolderIntent(context, tree)
                if (folderIntent.action == Intent.ACTION_VIEW) {
                    assertEquals(root, folderIntent.data)
                    assertEquals(DocumentsContract.Document.MIME_TYPE_DIR, folderIntent.type)
                    assertTrue(folderIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                    assertEquals(tree, folderIntent.clipData?.getItemAt(0)?.uri)
                    assertEquals(0, folderIntent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } else {
                    assertEquals(Intent.ACTION_OPEN_DOCUMENT, folderIntent.action)
                    assertEquals(root, IntentCompat.getParcelableExtra(folderIntent, DocumentsContract.EXTRA_INITIAL_URI, Uri::class.java))
                }
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                val names = mutableListOf<String>()
                resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                    null, null, null)!!.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0)
                        names += name
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(1))
                        val expected = if (name == "notes.txt") "notes".toByteArray() else apk
                        assertArrayEquals(name, expected, resolver.openInputStream(uri)!!.use { it.readBytes() })
                        if (name == "Reader.apk") {
                            val install = savedReleaseIntent(context, uri)
                            assertEquals(Intent.ACTION_VIEW, install.action)
                            assertEquals(uri, install.data)
                            assertEquals("application/vnd.android.package-archive", install.type)
                            assertNull(install.clipData)
                        }
                    }
                }
                assertEquals(3, names.size)
                assertTrue("Raw APK, collision-safe second APK, and notes: $names", "Reader.apk" in names && names.count { it.endsWith(".apk") } == 2)
                server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(1_024_000))).throttleBody(4096, 100, TimeUnit.MILLISECONDS))
                tap(cancel)
                compose.waitUntil(15_000) { server.requestCount == 3 }
                compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
                fun advancing() = notifications.activeNotifications.firstOrNull {
                    it.notification.extras.getInt(Notification.EXTRA_PROGRESS) in 1..99 && it.notification.isOngoingTransfer()
                }
                compose.waitUntil(15_000) { advancing() != null }
                capture("active")
                runBlocking {
                    assertFalse(ReleaseDownloads.enqueue(context, cancel, release, tree.toString(), false, forumUser.username) {
                        error("Duplicate resolved again")
                    })
                }
                val progress = requireNotNull(advancing())
                assertEquals("Pocket Reader v1.2.3", progress.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
                val progressText = progress.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
                assertTrue(progressText.contains("${progress.notification.extras.getInt(Notification.EXTRA_PROGRESS)}%"))
                assertTrue(progressText.contains(android.text.format.Formatter.formatShortFileSize(context, 1_024_000L)))
                progress.notification.actions.single { it.title == "Cancel" }.actionIntent.send()
                compose.waitUntil(10_000) { notifications.activeNotifications.none { it.key == progress.key } }
                compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
                assertEquals(3, server.requestCount)
                server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Sign in</html>"))
                tap(landingPage)
                val failure = resultContaining("host returned a webpage")
                assertNotNull(failure.contentIntent)
                assertTrue(failure.actions.orEmpty().none { it.title.toString() == context.getString(R.string.download_open_folder) })
                server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "60"))
                tap(unavailable)
                resultContaining("HTTP 429")
                tap(unavailable)
                resultContaining("asked you to wait")
                assertFalse("Cancelling must not post a failure", notifications.activeNotifications.any {
                    it.tag == "release-result" && it.id == progress.id
                })
                assertEquals("Retry-After prevented a second host request", 5, server.requestCount)
                resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)!!.use {
                    assertEquals("No cancelled or failed file", 3, it.count)
                }
                val request = server.takeRequest(1, TimeUnit.SECONDS)!!
                assertEquals("GET", request.method)
                assertTrue(request.getHeader("User-Agent").orEmpty().contains("MobilismMaterial/"))
                assertNull(request.getHeader("Authorization"))
                assertNull(request.getHeader("Cookie"))
                preferencesContext.getSharedPreferences("release-host-cooldowns", Context.MODE_PRIVATE).edit().clear().commit()
                resolvedBatchUrl = server.url("/batch.apk").toString()
                server.enqueue(MockResponse().setHeader("Content-Type", "application/vnd.android.package-archive")
                    .setBody(Buffer().write(apk)))
                compose.runOnIdle { batch = true }
                compose.onNodeWithText("Download all").performClick()
                compose.waitUntil(30_000) { compose.onAllNodesWithText("1 saved").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("1 failed").performClick()
                compose.onNodeWithText("Broken Reader").performClick()
                compose.runOnIdle { assertEquals(broken.id, openedFailure) }
                val watched = AppLibraryStore(preferencesContext).state.value.filter { it.watched }.map { it.release.id }
                assertTrue(watched.containsAll(listOf(81L, 801L, 902L)))
                assertFalse(watched.any { it in listOf(80L, 802L, 901L) })
                assertEquals(6, server.requestCount)
                resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)!!.use {
                    assertEquals("Good update was saved despite the other failure", 4, it.count)
                }
            } finally {
                runBlocking {
                    repository.removeKey(DebridProvider.Mobilism)
                    forum.signOut()
                }
                if (context.contentResolver.persistedUriPermissions.any { it.uri == tree }) {
                    val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                    DocumentsContract.deleteDocument(context.contentResolver, root)
                } else device.executeShellCommand("rmdir /sdcard/Documents/$folderName")
            }
        }
    }

    private fun Notification.isOngoingTransfer() =
        channelId == ReleaseDownloads.TAG && flags and Notification.FLAG_ONGOING_EVENT != 0

    private fun button(device: UiDevice, label: String) {
        val button = device.wait(Until.findObject(By.text(Pattern.compile(Pattern.quote(label), Pattern.CASE_INSENSITIVE))), 10_000)
        assertNotNull("Folder picker: $label", button)
        button.click()
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().use { bytes ->
        ZipOutputStream(bytes).use { zip ->
            for ((name, body) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body)
                zip.closeEntry()
            }
        }
        bytes.toByteArray()
    }
}
