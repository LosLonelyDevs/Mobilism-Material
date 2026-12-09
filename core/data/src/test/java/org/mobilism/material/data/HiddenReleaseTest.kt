package org.mobilism.material.data

import org.junit.Assert.*
import org.junit.Test

class HiddenReleaseTest {
    private fun release(title: String, section: ContentSection = ContentSection.Books, id: Long = 1, pkg: String? = null) =
        Release(id, title, "", null, 0, 0, 0, section = section, storePackage = pkg)

    @Test fun savedArtworkIsOptionalAndDoesNotAffectMatching() {
        val release = release("Atlas v1.2", ContentSection.Apps, pkg = "org.example.atlas")
        val legacy = HiddenRelease.from(release)
        val withImage = HiddenRelease.from(release.copy(thumbnail = "https://example.org/atlas.png"))
        assertNull(HiddenRelease.decode(legacy.encode()).thumbnail)
        assertEquals(withImage, HiddenRelease.decode(withImage.encode()))
        assertTrue(legacy.matches(withImage))
    }

    @Test fun matchesVersionsUsingPackageThenTitleWithinSection() {
        for (section in listOf(ContentSection.Apps, ContentSection.Games)) {
            val rules = listOf(HiddenRelease.from(release("Atlas v1.2 [Paid]", section, pkg = "org.example.atlas")))
            assertTrue(rules.hides(release("Atlas 2.0", section, 2)))
            assertTrue(rules.hides(release("Atlas v2.0", section, 2).copy(section = null)))
            assertTrue(rules.hides(release("New Atlas v3.0", section, 3, "org.example.atlas")))
            assertFalse(rules.hides(release("Atlas v2.0", section, 4, "org.example.other")))
            assertFalse(rules.hides(release("Atlas v2.0", ContentSection.Books, 5)))
        }
    }

    @Test fun matchesFormatsEditionsAndNamedSeries() {
        val book = listOf(HiddenRelease.from(release("Atlas (2nd Edition) by A. Writer (.PDF)")))
        assertTrue(book.hides(release("Atlas by A. Writer (.ePUB)", id = 2)))
        assertFalse(book.hides(release("Atlas by B. Writer (.ePUB)", id = 3)))
        val series = listOf(HiddenRelease.from(release("Dawn (Night Watch #2) by A. Writer (.ePUB)")))
        assertTrue(series.single().series)
        assertTrue(series.hides(release("Dusk (Night Watch, Book 3) by A. Writer (.PDF)", id = 4)))
        assertFalse(series.hides(release("Dusk (Sea Watch #3) by A. Writer (.PDF)", id = 5)))
    }

    @Test fun groupsDatedAndNumberedIssuesWithoutHidingSimilarPublications() {
        val rules = listOf(HiddenRelease.from(release("Science - October 2026 (.PDF)")))
        assertTrue(rules.single().series)
        assertTrue(rules.hides(release("Science - Issue 43, 25 November 2026 (.PDF)", id = 2)))
        assertFalse(rules.hides(release("Science News - November 2026 (.PDF)", id = 3)))
        assertFalse(rules.hides(release("Science Fiction by A. Writer (.PDF)", id = 4)))
    }
}
