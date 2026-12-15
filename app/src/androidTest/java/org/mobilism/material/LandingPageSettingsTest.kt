package org.mobilism.material

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mobilism.material.data.ContentSection
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.data.FeedOrder
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.settings.LandingPage
import org.mobilism.material.settings.LandingPageStore
import org.mobilism.material.ui.BrowseTab
import org.mobilism.material.ui.TabsScreen

@RunWith(AndroidJUnit4::class)
class LandingPageSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var context: Context

    @Before fun isolatedPreferences() {
        context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("landing-test-$name", mode)
        }
        clearPreferences()
    }

    @After fun clearPreferences() {
        context.getSharedPreferences("material-appearance", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("material-navigation", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun pickerDefaultsToAppsHomeAndPersistsBooksTop() {
        val store = LandingPageStore(context)
        val appearance = AppearanceStore(context)
        assertEquals(LandingPage(), store.state.value)
        compose.setContent {
            val page by store.state.collectAsState()
            val appearanceState by appearance.state.collectAsState()
            MobilismTheme(reduceMotion = true) {
                TabsScreen(appearanceState, appearance, false, page, store::select) {}
            }
        }
        compose.onNodeWithText("Apps · Home").assertIsDisplayed()
        compose.onNodeWithText("Default Tab").performClick()
        compose.onNode(hasText("Home") and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("Books").performClick()
        compose.onNode(hasText("Top") and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasText("Top") and isSelected()).assertIsDisplayed()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.waitForIdle(500, 5_000)
        val screenshot = File(compose.activity.getExternalFilesDir(null), "screenshots/landing-page.png")
        screenshot.parentFile?.mkdirs()
        screenshot.outputStream().use {
            automation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        compose.onNodeWithText("Save").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("Books · Top").assertIsDisplayed()
        assertEquals(LandingPage(ContentSection.Books, FeedOrder.Top), LandingPageStore(context).state.value)
    }

    @Test fun defaultTabDialogKeepsItsSizeWhenCategoriesAreEnabled() {
        val appearance = AppearanceStore(context)
        val categories = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            val appearanceState by appearance.state.collectAsState()
            MobilismTheme(reduceMotion = true) {
                TabsScreen(appearanceState, appearance, categories.value, LandingPage(), {}) {}
            }
        }
        compose.onNodeWithText("Default Tab").performClick()
        val dialog = compose.onNodeWithTag("default-tab-dialog")
        val original = dialog.getUnclippedBoundsInRoot()
        compose.onNodeWithText("Books").performClick()
        categories.value = true
        compose.onNode(hasText("Categories") and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
        assertEquals(original, dialog.getUnclippedBoundsInRoot())
        compose.onNodeWithText("Save").assertIsDisplayed()
    }

    @Test fun dragOrderSurvivesVisibilityChangesAndRestart() {
        val store = LandingPageStore(context)
        val appearance = AppearanceStore(context)
        compose.setContent {
            val page by store.state.collectAsState()
            val state by appearance.state.collectAsState()
            MobilismTheme(reduceMotion = true) {
                TabsScreen(state, appearance, true, page, store::select) {}
            }
        }
        compose.onNodeWithTag("drag-Top").performTouchInput {
            swipe(center, center.copy(y = center.y - height * 2.3f))
        }
        val order = listOf(BrowseTab.Top, BrowseTab.Home, BrowseTab.Latest, BrowseTab.Categories)
        compose.runOnIdle { assertEquals(order, AppearanceStore(context).state.value.visibleBrowseTabs(true)) }
        compose.onNodeWithText("Home").performClick()
        compose.onNodeWithText("Apps · Top").assertIsDisplayed()
        compose.onNodeWithText("Latest").performClick()
        compose.onNodeWithText("Top").performClick()
        compose.onNodeWithText("Categories").assertIsNotEnabled()
        compose.onNodeWithText("Apps · Categories").assertIsDisplayed()
        compose.onNodeWithText("Top").performClick()
        compose.runOnIdle {
            assertEquals(listOf(BrowseTab.Top, BrowseTab.Categories), AppearanceStore(context).state.value.visibleBrowseTabs(true))
            assertEquals(BrowseTab.Categories, LandingPageStore(context).state.value.tab)
        }
    }

    @Test fun explicitLandingPageOverridesLegacySectionAndInvalidValuesFallBack() {
        val preferences = context.getSharedPreferences("material-navigation", Context.MODE_PRIVATE)
        preferences.edit().putString("section", "Books").commit()
        val store = LandingPageStore(context)
        assertEquals(LandingPage(ContentSection.Books), store.state.value)
        store.select(LandingPage(ContentSection.Apps, FeedOrder.Latest))
        preferences.edit().putString("section", "Games").commit()
        assertEquals(LandingPage(ContentSection.Apps, FeedOrder.Latest), LandingPageStore(context).state.value)
        preferences.edit().putString("landing-section", "missing").putString("landing-order", "missing").commit()
        assertEquals(LandingPage(), LandingPageStore(context).state.value)
    }
}
