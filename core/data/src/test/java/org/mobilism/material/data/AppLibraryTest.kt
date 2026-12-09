package org.mobilism.material.data

import org.junit.Assert.*
import org.junit.Test

class AppLibraryTest {
    private fun release(id: Long, version: String) = Release(id, "Example v$version [Premium]", "author", null, 0, 0, 0,
        contentHtml = "<p>Long description</p><a href=\"https://play.google.com/store/apps/details?id=org.example.app\">Play</a>", section = ContentSection.Apps)

    @Test fun movingWatchPreservesDownloadedHistory() {
        val first = release(1, "1.0")
        val second = release(2, "2.0")
        var entries = AppLibrary.watch(emptyList(), first, true)
        entries = AppLibrary.downloaded(entries, first, true)
        entries = AppLibrary.watch(entries, second, true)
        assertEquals(listOf(2L), entries.filter { it.watched }.map { it.release.id })
        assertEquals(listOf(1L), entries.filter { it.downloaded }.map { it.release.id })
        entries = AppLibrary.watch(entries, second, false)
        assertEquals(1, entries.size)
        assertTrue(entries.single().downloaded)
    }

    @Test fun downloadDateBelongsToTheReleaseAndSurvivesRetriesAndUndo() {
        val old = release(1, "1.0")
        val next = release(2, "2.0")
        val followed = listOf(LibraryEntry(AppLibrary.compact(old), watched = true, savedAt = 100))
        val marked = AppLibrary.downloaded(followed, old, true, downloadedAt = 200)
        assertEquals(200L, marked.single().downloadedAt)
        assertEquals(marked, AppLibrary.downloaded(marked, old, true, downloadedAt = 300))
        val upgraded = AppLibrary.completedDownload(marked, next)
        assertEquals(200L, upgraded.single { it.release.id == old.id }.downloadedAt)
        assertTrue(upgraded.single { it.release.id == next.id }.downloadedAt!! > 200L)
        assertEquals(upgraded, LibraryJson.decode(LibraryJson.encode(upgraded)))
        val removed = AppLibrary.downloaded(marked, old, false)
        assertNull(removed.single().downloadedAt)
        assertEquals(marked, AppLibrary.downloaded(removed, old, true, downloadedAt = marked.single().downloadedAt))
        val legacy = followed.single().copy(downloaded = true)
        assertNull(LibraryJson.decode(LibraryJson.encode(listOf(legacy))).single().downloadedAt)
    }

    @Test fun finishedDownloadAdvancesWatchAndKeepsHistoryAndNewerUpdate() {
        val old = release(1, "1.0")
        val saved = release(2, "2.0")
        val newer = release(3, "3.0")
        val watched = LibraryEntry(old, watched = true, downloaded = true, linkedPackage = "org.example.app",
            checkedAt = 123L, latest = newer, update = newer)
        val entries = AppLibrary.completedDownload(listOf(watched), saved)
        val current = entries.single { it.watched }
        assertEquals(2L, current.release.id)
        assertEquals("org.example.app", current.linkedPackage)
        assertEquals(123L, current.checkedAt)
        assertEquals(3L, FollowingVersions.evaluate(current, null, emptyList()).update?.id)
        assertEquals(setOf(1L, 2L), entries.filter { it.downloaded }.map { it.release.id }.toSet())
        assertEquals(entries, AppLibrary.completedDownload(entries, old))
        assertEquals(entries, AppLibrary.completedDownload(entries, saved))
        val finished = AppLibrary.completedDownload(entries, newer).single { it.watched }
        assertNull(FollowingVersions.evaluate(finished, null, emptyList()).update)
        assertEquals(3L, FollowingVersions.evaluate(finished, InstalledVersion("org.example.app", "Example", "2.0", 0),
            emptyList()).update?.id)
    }

    @Test fun olderFollowsRecoverOnlyForumCategoriesAndNewFollowsRememberTheirCategoryName() {
        fun restored(url: String, id: Long? = null, name: String? = null): Release {
            val original = release(42, "1.0").copy(browserUrl = url, categoryId = id, categoryName = name)
            return LibraryJson.decode(LibraryJson.encode(listOf(LibraryEntry(original, watched = true)))).single().release
        }
        assertEquals(42L, restored("https://forum.mobilism.org/viewtopic.php?f=42&t=99").categoryId)
        assertNull(restored("https://example.invalid/page?f=42").categoryId)
        assertNull(restored("https://forum.mobilism.org/viewtopic.php?t=99").categoryId)
        val saved = restored("https://forum.mobilism.org/viewtopic.php?t=99", 7, "Photography")
        assertEquals(7L, saved.categoryId)
        assertEquals("Photography", saved.categoryName)
    }

    @Test fun roundTripKeepsFlagsIdentityAndUpdateWithoutPostBody() {
        val entry = LibraryEntry(AppLibrary.compact(release(1, "1.0")), true, true, 123L, 456L, AppLibrary.compact(release(2, "2.0")))
        val json = LibraryJson.encode(listOf(entry))
        assertFalse(json.contains("Long description"))
        assertEquals(listOf(entry), LibraryJson.decode(json))
        assertEquals("org.example.app", ReleaseVersions.packageName(LibraryJson.decode(json).single().release))
    }

    @Test fun downloadedAndWatchFlagsAreIndependentAndDuplicateSafe() {
        val release = release(1, "1.0")
        var entries = AppLibrary.downloaded(emptyList(), release, true)
        entries = AppLibrary.downloaded(entries, release, true)
        entries = AppLibrary.watch(entries, release, true)
        entries = AppLibrary.downloaded(entries, release, false)
        assertEquals(1, entries.size)
        assertTrue(entries.single().watched)
        assertFalse(entries.single().downloaded)
        assertTrue(AppLibrary.watch(entries, release, false).isEmpty())
    }

    @Test fun downloadCanAutoWatchWithoutChangingOtherReleaseHistory() {
        val older = release(1, "1.0")
        val newer = release(2, "2.0")
        var entries = AppLibrary.downloaded(emptyList(), newer, true, autoWatch = true)
        assertTrue(entries.single().watched)
        assertTrue(entries.single().downloaded)
        entries = AppLibrary.downloaded(entries, older, true, autoWatch = true)
        entries = AppLibrary.downloaded(entries, older, true, autoWatch = true)
        assertEquals(listOf(2L), entries.filter { it.watched }.map { it.release.id })
        assertEquals(setOf(1L, 2L), entries.filter { it.downloaded }.map { it.release.id }.toSet())
        entries = AppLibrary.downloaded(entries, newer, false, autoWatch = true)
        assertTrue(entries.first { it.release.id == 2L }.watched)
        assertFalse(entries.first { it.release.id == 2L }.downloaded)
        assertEquals(entries, LibraryJson.decode(LibraryJson.encode(entries)))
    }

    @Test fun disabledAutoWatchAndNonAppDownloadsDoNotCreateWatches() {
        val app = release(1, "1.0")
        assertFalse(AppLibrary.downloaded(emptyList(), app, true, autoWatch = false).single().watched)
        assertFalse(AppLibrary.downloaded(emptyList(), app.copy(section = ContentSection.Books), true, autoWatch = true).single().watched)
        assertTrue(AppLibrary.downloaded(emptyList(), app, false, autoWatch = true).isEmpty())
    }

    @Test fun trackerKeepsTvVariantsAndNumberedPreviewsSeparate() {
        val stable = release(1, "1.0")
        assertFalse(ReleaseVersions.isNewer(release(2, "2.0").copy(title = "Example v2.0 [TV]"), stable))
        assertFalse(ReleaseVersions.isNewer(release(2, "2.0-beta1"), stable))
        assertFalse(ReleaseVersions.isNewer(release(2, "2.0rc2"), stable))
        assertFalse(ReleaseVersions.isNewer(release(2, "2.0-unknown"), stable))
        assertTrue(ReleaseVersions.isNewer(release(2, "2.0"), stable))
    }

    @Test fun undoUnfollowKeepsDownloadedMarkAndNotificationState() {
        val original = LibraryEntry(release(1, "1.0"), watched = true, downloaded = true,
            linkedPackage = "org.example.app", lastNotifiedVersion = "2.0||false", latest = AppLibrary.compact(release(2, "2.0")))
        val unfollowed = AppLibrary.watch(listOf(original), original.release, false)
        val restored = AppLibrary.restore(unfollowed, original).single()
        assertTrue(restored.watched)
        assertTrue(restored.downloaded)
        assertEquals(original.lastNotifiedVersion, restored.lastNotifiedVersion)
        val persisted = LibraryJson.decode(LibraryJson.encode(listOf(restored))).single()
        assertEquals(original.linkedPackage, persisted.linkedPackage)
        assertEquals(original.latest, persisted.latest)
        assertEquals(original.lastNotifiedVersion, persisted.lastNotifiedVersion)
    }
}
