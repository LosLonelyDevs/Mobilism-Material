package org.mobilism.material.data

import java.util.Locale

data class InstalledVersion(val packageName: String, val name: String, val version: String, val versionCode: Long)
data class FollowingVersionResult(val latest: Release?, val update: Release?, val comparable: Boolean)

object FollowingVersions {
    fun baseline(entry: LibraryEntry, installed: InstalledVersion?): ReleaseTitle = installed?.let {
        ReleaseTitle(it.name, it.version.trim().removePrefix("v"), it.versionCode.toString())
    } ?: ReleaseTitles.parse(entry.release.title)

    fun packageName(entry: LibraryEntry) = entry.linkedPackage ?: ReleaseVersions.packageName(entry.release)

    fun matchingInstalled(entry: LibraryEntry, apps: List<InstalledVersion>): InstalledVersion? {
        val known = packageName(entry) ?: return null
        return apps.firstOrNull { it.packageName == known }
    }

    fun matches(entry: LibraryEntry, candidate: Release): Boolean {
        if (candidate.id == entry.release.id) return true
        val known = packageName(entry) ?: return false
        if (ReleaseVersions.packageName(candidate) != known) return false
        return ReleaseVersions.samePlatform(entry.release, candidate)
    }

    fun evaluate(entry: LibraryEntry, installed: InstalledVersion?, candidates: List<Release>): FollowingVersionResult {
        val current = baseline(entry, installed)
        val acknowledged = entry.acknowledged?.takeIf { matches(entry, it) }
        val acknowledgedTitle = acknowledged?.appTitle
        val eligible = (candidates + listOfNotNull(entry.latest, entry.update, entry.release)).distinctBy { it.id }
            .filter { candidate ->
                matches(entry, candidate) &&
                    (ReleaseVersions.isPreview(current) || !ReleaseVersions.isPreview(ReleaseTitles.parse(candidate.title))) &&
                    ReleaseVersions.compare(ReleaseTitles.parse(candidate.title), ReleaseTitles.parse(candidate.title)) != null
            }
        val latest = eligible.filter { candidate ->
            if (acknowledgedTitle == null) return@filter true
            val title = candidate.appTitle
            val markedBuild = acknowledgedTitle.build?.toLongOrNull()
            val candidateBuild = title.build?.toLongOrNull()
            // A later, correctly numbered post can follow a typo such as 13.2 for installed 1.3.2.
            if (candidateBuild != null && markedBuild != null && candidateBuild != markedBuild &&
                candidate.publishedAt > 0 && acknowledged.publishedAt > 0) {
                if (candidateBuild > markedBuild && candidate.publishedAt > acknowledged.publishedAt) return@filter true
                if (candidateBuild < markedBuild && candidate.publishedAt < acknowledged.publishedAt) return@filter false
            }
            ReleaseVersions.newerThan(title, acknowledgedTitle) ||
                (installed != null && installed.versionCode == markedBuild && candidateBuild == null &&
                    candidate.publishedAt > acknowledged.publishedAt && title.version != acknowledgedTitle.version &&
                    ReleaseVersions.newerThan(title, current))
        }.maxWithOrNull { a, b -> ReleaseVersions.compare(a.appTitle, b.appTitle) ?: 0 }
        return FollowingVersionResult(latest ?: acknowledged, latest?.takeIf { ReleaseVersions.newerThan(it.appTitle, current) },
            ReleaseVersions.compare(current, current) != null)
    }

    fun notificationKey(release: Release): String {
        val title = ReleaseTitles.parse(release.title)
        return listOf(title.version?.lowercase(Locale.ROOT), title.build, ReleaseVersions.isPreview(title).toString()).joinToString("|")
    }
}
