package org.mobilism.material.ui

import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.CustomCategory
import org.mobilism.material.data.ReleaseCategory
import org.mobilism.material.settings.AppearanceState
import org.mobilism.material.designsystem.ThemeCatalog
import androidx.compose.ui.graphics.luminance

class CategoryPageTest {
    @Test fun categoryColorsUseDistinctAccentsAndReadableLabelsAcrossThemes() {
        for (theme in ThemeCatalog.builtIn) {
            val palette = categoryPalette(theme)
            assertTrue(theme.name, palette.map { it.top }.distinct().size >= 6)
            for (tone in palette) {
                val text = theme.colors.onSurface.luminance()
                val base = tone.base.luminance()
                assertTrue(theme.name, (maxOf(text, base) + 0.05f) / (minOf(text, base) + 0.05f) >= 4.5f)
            }
        }
    }

    @Test fun iconColorsAreBalancedAndIndependentOfNamesOrderAndSearch() {
        val palette = categoryPalette(ThemeCatalog.default)
        val custom = categoryIcons.distinctBy { it.key }.map {
            CustomCategory(it.key, ContentSection.Apps, it.key, icon = it.key)
        }
        val choices = categoryChoices(emptyList(), custom)
        val colors = categoryColors(choices, emptyList(), palette)
        val counts = palette.map { tone -> colors.values.count { it == tone } }
        assertEquals(8, counts.size)
        assertTrue(counts.max() - counts.min() <= 1)
        assertEquals(colors, categoryColors(choices.reversed(), emptyList(), palette))

        val original = ReleaseCategory(424, "Business", "Fiction")
        val renamed = custom.first { it.icon == "briefcase" }.copy(id = "new", name = "Work")
        val subset = categoryChoices(listOf(original), listOf(renamed))
        val filtered = categoryColors(subset, listOf(original), palette)
        assertEquals(colors.getValue("custom-briefcase"), filtered.getValue("custom-new"))
        assertEquals(filtered.getValue("custom-new"), filtered.getValue("forum-424"))
        val translated = categoryChoices(listOf(original.copy(group = "Translated")), emptyList())
        assertEquals(filtered.getValue("group-Fiction"),
            categoryColors(translated, listOf(original), palette).getValue("group-Translated"))
    }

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
