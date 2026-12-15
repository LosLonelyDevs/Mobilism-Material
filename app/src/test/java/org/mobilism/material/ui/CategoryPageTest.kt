package org.mobilism.material.ui

import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.CustomCategory
import org.mobilism.material.data.ReleaseCategory
import org.mobilism.material.settings.AppearanceState

class CategoryPageTest {
    @Test fun personalCategoriesSortBetweenBuiltInsAndKeepTheirOwnIds() {
        val choices = categoryChoices(listOf(ReleaseCategory(2, "Weather"), ReleaseCategory(1, "Books")),
            listOf(CustomCategory("1", ContentSection.Apps, "Maps")))
        val row = categoryBrowserRows(choices, "").single()
        assertNull(row.group)
        assertEquals(listOf("forum-1", "custom-1", "forum-2"), row.choices.map { it.key })
        assertEquals("1", categoryBrowserRows(choices, "map").single().choices.single().custom?.id)
        assertTrue(categoryBrowserRows(choices, "On this device").isEmpty())
    }

    @Test fun personalCategoriesCanAppearOnEitherSideOfAForumGroup() {
        val choices = categoryChoices(listOf(ReleaseCategory(3, "Romance", "Fiction"), ReleaseCategory(4, "Audiobooks")),
            listOf(CustomCategory("a", ContentSection.Books, "Art"), CustomCategory("b", ContentSection.Books, "History")))
        assertEquals(listOf("custom-a", "forum-4", "group-Fiction", "custom-b"),
            categoryBrowserRows(choices, "").map { it.key })
        assertEquals(3L, categoryBrowserRows(choices, "fiction").single().choices.single().forum?.id)
    }

    @Test fun categoriesAreVisibleByDefaultAndCanBeHidden() {
        assertTrue(BrowseTab.Categories in AppearanceState().visibleBrowseTabs())
        val appearance = AppearanceState(browseTabs = listOf(BrowseTab.Home))
        assertEquals(listOf(BrowseTab.Home), appearance.visibleBrowseTabs())
    }

    @Test fun categoriesCanBeTheOnlyTab() {
        val appearance = AppearanceState(browseTabs = listOf(BrowseTab.Categories))
        assertEquals(listOf(BrowseTab.Categories), appearance.visibleBrowseTabs())
    }
}
