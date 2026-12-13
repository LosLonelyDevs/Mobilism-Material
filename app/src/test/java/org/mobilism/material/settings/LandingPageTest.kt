package org.mobilism.material.settings

import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.FeedOrder
import org.mobilism.material.ui.BrowseTab

class LandingPageTest {
    @Test fun defaultAndInvalidSettingsOpenAppsHome() {
        assertEquals(LandingPage(), LandingPage.parse(null, null))
        assertEquals(LandingPage(), LandingPage.parse("missing", "missing"))
    }

    @Test fun savedFeedChoicesKeepTheirSectionAndOrder() {
        assertEquals(LandingPage(ContentSection.Apps, FeedOrder.Latest), LandingPage.parse("Apps", "Latest"))
        assertEquals(LandingPage(ContentSection.Books, FeedOrder.Top), LandingPage.parse("Books", "Top"))
    }

    @Test fun eachSectionRestoresAllTabsIncludingCategories() {
        ContentSection.entries.forEach { section ->
            BrowseTab.entries.forEach { tab ->
                assertEquals(LandingPage(section, tab), LandingPage.parse(section.name, tab.name))
            }
        }
    }
}
