package org.mobilism.material.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

data class LibraryEntry(
    val release: Release,
    val watched: Boolean = false,
    val downloaded: Boolean = false,
    val savedAt: Long = System.currentTimeMillis(),
    val checkedAt: Long? = null,
    val update: Release? = null,
    val linkedPackage: String? = null,
    val latest: Release? = null,
    val lastNotifiedVersion: String? = null,
    val checkError: String? = null,
    val acknowledged: Release? = null,
    val downloadedAt: Long? = null,
)

/** Local release records. A watch follows one app; downloaded history keeps individual releases. */
object AppLibrary {
    fun linkedFollowPackages(entries: List<LibraryEntry>): Set<String> = entries.asSequence().filter { it.watched }
        .mapNotNull { it.linkedPackage ?: it.release.storePackage ?: ReleaseVersions.packageName(it.release) }.toSet()

    fun watch(entries: List<LibraryEntry>, release: Release, enabled: Boolean): List<LibraryEntry> {
        val previous = entries.firstOrNull { it.watched && ReleaseVersions.sameApp(it.release, release) }
        val result = entries.map { entry ->
            if (ReleaseVersions.sameApp(entry.release, release)) entry.copy(watched = false, update = null, checkedAt = null) else entry
        }.toMutableList()
        if (enabled) {
            val index = result.indexOfFirst { it.release.id == release.id }
            val entry = (result.getOrNull(index) ?: LibraryEntry(compact(release))).copy(
                watched = true, linkedPackage = previous?.linkedPackage ?: ReleaseVersions.packageName(release),
                lastNotifiedVersion = previous?.lastNotifiedVersion,
                acknowledged = previous?.acknowledged,
            )
            if (index >= 0) result[index] = entry else result.add(0, entry)
        }
        return result.filter { it.watched || it.downloaded }
    }

    fun downloaded(entries: List<LibraryEntry>, release: Release, enabled: Boolean, autoWatch: Boolean = false,
        downloadedAt: Long? = System.currentTimeMillis()): List<LibraryEntry> {
        val result = entries.toMutableList()
        val index = result.indexOfFirst { it.release.id == release.id }
        val previous = result.getOrNull(index) ?: LibraryEntry(compact(release))
        val entry = previous.copy(downloaded = enabled, downloadedAt = when {
            !enabled -> null
            previous.downloaded -> previous.downloadedAt
            else -> downloadedAt
        })
        if (index >= 0) result[index] = entry else if (enabled) result.add(0, entry)
        val saved = result.filter { it.watched || it.downloaded }
        // Opening an older release must not move an existing watch backwards.
        return if (enabled && autoWatch && release.section == ContentSection.Apps &&
            saved.none { it.watched && ReleaseVersions.sameApp(it.release, release) }) {
            watch(saved, release, true)
        } else saved
    }

    fun compact(release: Release): Release {
        val appPackage = ReleaseVersions.packageName(release)
        return release.copy(
            contentHtml = appPackage?.let { "<a href=\"https://play.google.com/store/apps/details?id=$it\">Store</a>" }.orEmpty(),
            images = emptyList(), downloadLinks = emptyList(),
        )
    }

    fun completedDownload(entries: List<LibraryEntry>, release: Release): List<LibraryEntry> {
        val saved = downloaded(entries, release, true)
        if (release.section != ContentSection.Apps) return saved
        val candidatePackage = release.storePackage ?: ReleaseVersions.packageName(release)
        val previous = saved.singleOrNull { entry ->
            val knownPackage = entry.linkedPackage ?: entry.release.storePackage ?: ReleaseVersions.packageName(entry.release)
            entry.watched && ReleaseVersions.isNewer(release, entry.release) &&
                (candidatePackage == null || knownPackage == null || candidatePackage == knownPackage)
        } ?: return saved
        val newer = FollowingVersions.evaluate(previous, null, listOf(release)).latest
            ?.takeIf { ReleaseVersions.isNewer(it, release) }
        return saved.mapNotNull { entry ->
            when (entry.release.id) {
                release.id -> previous.copy(release = compact(release), downloaded = true, downloadedAt = entry.downloadedAt,
                    latest = newer, update = newer)
                previous.release.id -> entry.takeIf { it.downloaded }?.copy(watched = false, latest = null, update = null)
                else -> entry
            }
        }
    }

    fun restore(entries: List<LibraryEntry>, entry: LibraryEntry): List<LibraryEntry> {
        val existing = entries.firstOrNull { it.release.id == entry.release.id }
        val otherWatch = entries.any { it.release.id != entry.release.id && it.watched && ReleaseVersions.sameApp(it.release, entry.release) }
        val restored = entry.copy(watched = existing?.watched == true || (entry.watched && !otherWatch),
            downloaded = existing?.downloaded == true || entry.downloaded,
            downloadedAt = if (existing?.downloaded == true) existing.downloadedAt else entry.downloadedAt)
        return (listOf(restored) + entries.filterNot { it.release.id == entry.release.id }).filter { it.watched || it.downloaded }
    }
}

object LibraryJson {
    fun encodeRelease(value: Release): String = releaseJson(value).toString()
    fun decodeRelease(value: String): Release = release(JSONObject(value))

    fun encode(entries: List<LibraryEntry>): String = JSONArray().apply {
        entries.forEach { entry -> put(JSONObject().apply {
            put("release", releaseJson(entry.release)); put("watched", entry.watched); put("downloaded", entry.downloaded)
            put("savedAt", entry.savedAt); put("checkedAt", entry.checkedAt)
            put("downloadedAt", entry.downloadedAt)
            put("update", entry.update?.let(::releaseJson))
            put("linkedPackage", entry.linkedPackage); put("latest", entry.latest?.let(::releaseJson))
            put("lastNotifiedVersion", entry.lastNotifiedVersion); put("checkError", entry.checkError)
            put("acknowledged", entry.acknowledged?.let(::releaseJson))
        }) }
    }.toString()

    fun decode(value: String): List<LibraryEntry> {
        val array = JSONArray(value)
        return (0 until array.length()).mapNotNull { index ->
            runCatching {
                val item = array.getJSONObject(index)
                LibraryEntry(
                    release = release(item.getJSONObject("release")), watched = item.optBoolean("watched"),
                    downloaded = item.optBoolean("downloaded"), savedAt = item.getLong("savedAt"),
                    downloadedAt = item.optLong("downloadedAt").takeIf { it > 0 },
                    checkedAt = if (item.has("checkedAt")) item.getLong("checkedAt") else null,
                    update = item.optJSONObject("update")?.let(::release),
                    linkedPackage = item.optString("linkedPackage").takeIf(String::isNotBlank),
                    latest = item.optJSONObject("latest")?.let(::release),
                    lastNotifiedVersion = item.optString("lastNotifiedVersion").takeIf(String::isNotBlank),
                    checkError = item.optString("checkError").takeIf(String::isNotBlank),
                    acknowledged = item.optJSONObject("acknowledged")?.let(::release),
                )
            }.getOrNull()
        }.filter { it.watched || it.downloaded }.distinctBy { it.release.id }
    }

    private fun releaseJson(value: Release) = JSONObject().apply {
        put("id", value.id); put("title", value.title); put("author", value.author); put("thumbnail", value.thumbnail)
        put("publishedAt", value.publishedAt); put("replies", value.replies); put("views", value.views)
        put("content", AppLibrary.compact(value).contentHtml); put("url", value.browserUrl); put("section", value.section?.name)
        put("categoryId", value.categoryId); put("categoryName", value.categoryName); put("storePackage", value.storePackage)
    }

    private fun release(value: JSONObject) = Release(
        id = value.getLong("id"), title = value.getString("title"), author = value.optString("author"),
        thumbnail = value.optString("thumbnail").takeIf(String::isNotBlank), publishedAt = value.optLong("publishedAt"),
        replies = value.optLong("replies"), views = value.optLong("views"), contentHtml = value.optString("content"),
        browserUrl = value.optString("url").takeIf(String::isNotBlank),
        section = ContentSection.entries.firstOrNull { it.name == value.optString("section") },
        categoryId = value.optLong("categoryId").takeIf { it > 0 } ?: value.optString("url").toHttpUrlOrNull()
            ?.takeIf { it.host in setOf("forum.mobilism.org", "mobilism.org", "www.mobilism.org") }
            ?.queryParameter("f")?.toLongOrNull()?.takeIf { it > 0 },
        categoryName = (value.opt("categoryName") as? String)?.takeIf(String::isNotBlank),
        storePackage = (value.opt("storePackage") as? String)?.takeIf(String::isNotBlank),
    )
}
