package org.mobilism.material

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.data.*
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.ui.*

class ForumCategoryNamesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun posterGroupsOpenOneLevelAndBackRestoresTheParentSearch() {
        val prefs = compose.activity.getSharedPreferences("category-browser", android.content.Context.MODE_PRIVATE)
        val original = prefs.getBoolean("posters", false)
        prefs.edit().putBoolean("posters", false).apply()
        val state = CategoryState(ContentSection.Books, listOf(
            ReleaseCategory(90001, "History", "Non-Fiction"),
            ReleaseCategory(90002, "Romance", "Fiction"),
            ReleaseCategory(90003, "Mystery", "Fiction"),
            ReleaseCategory(90004, "Comics"),
        ))
        var selection = emptySet<Long>()
        try {
            compose.setContent { MobilismTheme { CategoryBrowser(state, null, {}) { selection = it.categoryIds } } }
            compose.waitUntil(10_000) { compose.onAllNodes(isRoot()).fetchSemanticsNodes(false).isNotEmpty() }
            val folder = compose.onNodeWithText("Fiction")
            val single = compose.onNodeWithText("Comics")
            assertEquals(single.fetchSemanticsNode().boundsInRoot.height, folder.fetchSemanticsNode().boundsInRoot.height, 1f)
            folder.assertTextContains("2").performClick()
            compose.onNodeWithText("Romance").assertIsDisplayed()
            folder.performClick()
            compose.onNodeWithText("Romance").assertDoesNotExist()
            compose.onNodeWithContentDescription("Show category posters").performClick()
            assertTrue(prefs.getBoolean("posters", false))
            val fiction = compose.onNodeWithText("Fiction")
            val bounds = fiction.fetchSemanticsNode().boundsInRoot
            val comics = compose.onNodeWithText("Comics").fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.height > bounds.width && comics.right < bounds.left)
            val search = compose.onNode(hasSetTextAction())
            search.performTextReplacement("Fict")
            fiction.performClick()
            compose.onNodeWithText("Romance").assertIsDisplayed()
            compose.onNodeWithText("History").assertDoesNotExist()
            search.performTextReplacement("myst")
            compose.onNodeWithText("Romance").assertDoesNotExist()
            compose.onNodeWithText("Mystery").performClick()
            compose.runOnIdle { assertEquals(setOf(90003L), selection) }
            compose.onNodeWithContentDescription("Back").performClick()
            search.assertTextContains("Fict")
            compose.onNodeWithText("Non-Fiction").assertIsDisplayed()
            compose.onNodeWithContentDescription("Show category list").performClick()
            compose.onNodeWithText("Romance").assertIsDisplayed()
        } finally { prefs.edit().putBoolean("posters", original).apply() }
    }

    @Test fun scrollingClipsBothTopCornersOfTheList() {
        val state = CategoryState(ContentSection.Apps, List(60) { ReleaseCategory(90000L + it, "Item $it") })
        compose.setContent {
            MobilismTheme {
                Box(Modifier.fillMaxSize().background(Color.Magenta)) { CategoryBrowser(state, null, {}) {} }
            }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performTouchInput { swipeUp() }
        compose.waitForIdle()
        val pixels = list.captureToImage().toPixelMap()
        assertEquals(Color.Magenta, pixels[1, 1])
        assertEquals(Color.Magenta, pixels[pixels.width - 2, 1])
        assertNotEquals(Color.Magenta, pixels[pixels.width / 2, 1])
    }

    private fun localized(tag: String) = compose.activity.createConfigurationContext(
        Configuration(compose.activity.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
    )

    @Test fun knownIdsHaveLabelsAndUnknownOrPersonalNamesSurvive() {
        val hu = localized("hu").resources
        val en = localized("en").resources
        categoryIcons.mapNotNull { it.forumId }.forEach { id ->
            assertNotEquals("Missing category $id", "fallback", en.forumCategoryName(id, "fallback"))
            assertNotEquals("Missing category $id", "fallback", hu.forumCategoryName(id, "fallback"))
        }
        assertEquals("Business & Finance", en.forumCategoryName(424, "fallback"))
        assertEquals("Üzlet és pénzügyek", hu.forumCategoryName(424, "fallback"))
        assertEquals("Versenyjátékok", hu.forumCategoryName(453, "fallback"))
        val unknown = ReleaseCategory(999999, "New category", "New group")
        assertEquals(unknown, hu.localizedCategory(unknown))
        val custom = CustomCategory("personal", ContentSection.Books, "History")
        assertEquals("History", categoryChoices(emptyList(), listOf(custom)).single().name)
    }

    @Test fun hungarianBookSearchKeepsTheForumId() {
        val context = localized("hu")
        val state = CategoryState(ContentSection.Books, listOf(
            ReleaseCategory(1346, "History", "Non-Fiction"),
            ReleaseCategory(1292, "Romance", "Fiction"),
            ReleaseCategory(124, "Audiobooks"),
        ))
        var selected = emptySet<Long>()
        compose.setContent {
            CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides context.resources.configuration) {
                MobilismTheme { CategoryBrowser(state, null, {}) { selected = it.categoryIds } }
            }
        }
        compose.onNodeWithText("Hangoskönyvek").assertIsDisplayed()
        compose.onNodeWithText("Szépirodalom").assertIsDisplayed()
        val search = compose.onNode(hasSetTextAction())
        search.performTextReplacement("ismeretterjesztő")
        compose.onNodeWithText("Történelem").assertIsDisplayed()
        search.performTextReplacement("történ")
        compose.onNodeWithText("Történelem").performClick()
        compose.runOnIdle { assertEquals(setOf(1346L), selected) }
    }
}
