package org.mobilism.material

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.data.DebridRepository
import org.mobilism.material.data.DebridState
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.ui.SettingsScreen

class LanguageSettingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun searchByNativeNameTranslatedNameOrTag() {
        val repository = DebridRepository(compose.activity)
        compose.setContent {
            MobilismTheme {
                SettingsScreen(DebridState(), repository, {}, {}, {})
            }
        }
        val language = compose.onNodeWithText(compose.activity.getString(R.string.settings_language))
        val rowWidth = language.fetchSemanticsNode().boundsInRoot.width
        language.performClick()
        val menu = compose.onNodeWithTag("language-menu")
        assertTrue(menu.fetchSemanticsNode().boundsInRoot.width >= rowWidth * 0.95f)
        val search = compose.onNode(hasSetTextAction() and hasAnyAncestor(isPopup()))
        for (term in listOf("Magyar", "Hungarian", "hu")) {
            search.performTextReplacement(term)
            compose.onNode(hasText("Magyar") and !hasSetTextAction() and hasAnyAncestor(isPopup())).assertIsDisplayed()
            compose.onNode(hasText("English") and hasAnyAncestor(isPopup())).assertDoesNotExist()
        }
        search.performTextReplacement("xyz")
        compose.onNodeWithText(compose.activity.getString(R.string.language_no_matches)).assertIsDisplayed()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.language_search_clear)).performClick()
        compose.onNode(hasText("English") and hasAnyAncestor(isPopup())).assertIsDisplayed()
        compose.onNode(isSelected() and hasAnyAncestor(isPopup())).performClick()
        menu.assertDoesNotExist()
    }
}
