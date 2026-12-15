package org.mobilism.material.downloads

import android.os.Build
import androidx.work.WorkInfo
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.mobilism.material.MobilismApplication
import org.mobilism.material.R
import org.mobilism.material.data.AuthState
import org.mobilism.material.data.DebridState
import org.mobilism.material.data.FeatureGate
import org.mobilism.material.data.Release
import org.mobilism.material.data.forForumUser
import org.mobilism.material.data.hasPremiumAccount
import org.mobilism.material.settings.CpuArchitecture
import org.mobilism.material.settings.DownloadPreferences
import org.mobilism.material.settings.DownloadPreferencesStore
import org.mobilism.material.ui.DownloadGroups
import org.mobilism.material.ui.ReleaseContentParser

internal object FollowedUpdateDownloads {
    const val BATCH = "followed-update-download"
    const val RELEASE_ID = "updateReleaseId"
    private const val ATTEMPT = "batch-at:"
    private const val TOPIC = "release-id:"

    fun accountTag(owner: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(owner.lowercase(Locale.ROOT).toByteArray())
        return "release-owner:" + digest.joinToString("") { "%02x".format(it) }
    }

    fun topicTag(id: Long) = "$TOPIC$id"
    fun topicId(tags: Set<String>) = tags.firstOrNull { it.startsWith(TOPIC) }?.removePrefix(TOPIC)?.toLongOrNull()
    fun attemptTag() = "$ATTEMPT${System.currentTimeMillis()}"

    fun byRelease(work: List<WorkInfo>): Map<Long, WorkInfo> = work
        .filter { BATCH in it.tags || !it.state.isFinished }
        .mapNotNull { info ->
            topicId(info.tags)?.let { it to info }
        }
        .groupBy({ it.first }, { it.second }).mapValues { (_, items) ->
            items.firstOrNull { !it.state.isFinished } ?: items.maxBy { info ->
                info.tags.firstOrNull { it.startsWith(ATTEMPT) }?.removePrefix(ATTEMPT)?.toLongOrNull() ?: 0L
            }
        }

    fun eligible(info: WorkInfo?) = info == null || info.state == WorkInfo.State.FAILED || info.state == WorkInfo.State.CANCELLED

    fun activeBatch(info: WorkInfo) = BATCH in info.tags && !info.state.isFinished

    fun selectLink(release: Release, prefs: DownloadPreferences, premium: DebridState, deviceAbis: List<String>): String? {
        val content = ReleaseContentParser.parse(release.contentHtml, release.downloadLinks, release.browserUrl ?: "https://forum.mobilism.org/")
        val accepted = prefs.architecture?.let(::listOf) ?: deviceAbis.flatMap { DownloadGroups.architectures(it) }
        fun compatible(architectures: Set<CpuArchitecture>) = architectures.isEmpty() ||
            CpuArchitecture.Universal in architectures || architectures.any { it in accepted }
        val candidates = DownloadGroups.group(content.downloads, prefs, premium).mapNotNull { group ->
            val architecture = DownloadGroups.architectures(group.links.first().section.orEmpty())
            if (!compatible(architecture)) return@mapNotNull null
            val links = group.links.filter { link ->
                premium.supporting(link.url).isNotEmpty() &&
                    compatible(DownloadGroups.architectures(ReleaseFiles.directName(link.url).orEmpty()))
            }
            if (links.isEmpty()) return@mapNotNull null
            val rank = accepted.indexOfFirst { it in architecture }.takeIf { it >= 0 } ?: accepted.size
            rank to links
        }
        val best = candidates.minOfOrNull { it.first } ?: return null
        val mirrors = candidates.filter { it.first == best }.singleOrNull()?.second ?: return null
        // Distinct filenames or multiple links on one host can be variants or multipart downloads.
        val names = mirrors.mapNotNull { ReleaseFiles.directName(it.url)?.lowercase(Locale.ROOT) }.distinct()
        if (names.size > 1 || mirrors.distinctBy { org.mobilism.material.data.HostMatcher.key(it.url) }.size != mirrors.size) return null
        return mirrors.first().url
    }

    data class Resolved(val release: Release, val original: String, val direct: String)

    suspend fun resolve(app: MobilismApplication, id: Long, owner: String, folder: String): Resolved {
        fun checkSettings(): DownloadPreferences {
            val prefs = DownloadPreferencesStore(app).state.value
            if (!app.remoteControl.featureGates.value[FeatureGate.BatchDownloadsEnabled] || !app.developer.state.value.debridEnabled)
                throw DownloadProblem(app.getString(R.string.batch_disabled))
            if (!prefs.internalDownloads || prefs.downloadFolder != folder)
                throw DownloadProblem(app.getString(R.string.batch_choose_folder))
            return prefs
        }
        val prefs = checkSettings()
        if (app.repository.auth.value == AuthState.Restoring) app.repository.restoreSession()
        val auth = app.repository.auth.value
        if (auth !is AuthState.SignedIn || !auth.username.equals(owner, true))
            throw DownloadProblem(app.getString(R.string.download_premium_required))
        if (!app.debrid.state.value.hasPremiumAccount(auth)) app.debrid.load()
        val premium = app.debrid.state.value.forForumUser(auth)
        if (!premium.hasPremiumAccount(auth)) throw DownloadProblem(app.getString(R.string.download_premium_required))
        val release = app.repository.release(id)
        val original = selectLink(release, prefs, premium, Build.SUPPORTED_ABIS.toList())
            ?: throw DownloadProblem(app.getString(R.string.batch_choose_link))
        checkSettings()
        if (!app.debrid.permitsDownload(owner, original)) throw DownloadProblem(app.getString(R.string.download_premium_required))
        val direct = try { app.debrid.resolve(original) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { throw DownloadProblem(app.getString(R.string.batch_resolve_failed)) }
        checkSettings()
        return Resolved(release, original, direct)
    }
}
