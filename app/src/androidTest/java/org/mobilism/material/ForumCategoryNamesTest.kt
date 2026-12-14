package org.mobilism.material

import android.content.res.Configuration
import androidx.activity.ComponentActivity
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
