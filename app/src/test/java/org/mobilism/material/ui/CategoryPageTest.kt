package org.mobilism.material.ui

import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.settings.AppearanceState
import org.mobilism.material.settings.DeveloperPreferences

class CategoryPageTest {
    @Test fun categoryPageRequiresBothSwitches() {
        assertFalse(DeveloperPreferences().categoryPageActive)
        assertFalse(DeveloperPreferences(enabled = true).categoryPageActive)
        assertFalse(DeveloperPreferences(categoryPage = true).categoryPageActive)
        assertTrue(DeveloperPreferences(enabled = true, categoryPage = true).categoryPageActive)
    }

    @Test fun disablingTheOnlySelectedTabFallsBackWithoutChangingTheSelection() {
        val appearance = AppearanceState(browseTabs = listOf(BrowseTab.Categories))
        assertEquals(listOf(BrowseTab.Home), appearance.visibleBrowseTabs(false))
        assertEquals(listOf(BrowseTab.Categories), appearance.visibleBrowseTabs(true))
    }
}
