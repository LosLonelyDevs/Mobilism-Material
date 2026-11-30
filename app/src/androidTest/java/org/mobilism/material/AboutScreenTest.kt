package org.mobilism.material

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith
import org.mobilism.material.data.DebridRepository
import org.mobilism.material.data.DebridState
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.ui.AboutScreen
import org.mobilism.material.ui.LocalChangelogLoader
import org.mobilism.material.ui.REPOSITORY_URL
import org.mobilism.material.ui.SettingsScreen

@RunWith(AndroidJUnit4::class)
class AboutScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @After fun clearDeveloperPreferences() {
        compose.activity.getSharedPreferences("material-developer", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun tenIconTapsUnlockSubmenuAndDisablingRequiresUnlockAgain() {
        compose.activity.getSharedPreferences("material-developer", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val developer = org.mobilism.material.settings.DeveloperPreferencesStore(compose.activity)
        val repository = DebridRepository(compose.activity)
        var manualChecks = 0
        compose.setContent {
            var page by remember { mutableStateOf("settings") }
            val state by developer.state.collectAsState()
            androidx.compose.runtime.LaunchedEffect(state.enabled) {
                if (!state.enabled && page == "developer") page = "settings"
            }
            MobilismTheme(reduceMotion = true) {
                if (page == "about") AboutScreen(onBack = { page = "settings" }, developerMode = state.enabled,
                    onEnableDeveloperMode = developer::unlock)
                else if (page == "developer") org.mobilism.material.ui.DeveloperOptionsScreen(state,
                    developer::setVerboseLogging, developer::disable,
                    onBack = { page = "settings" }, onManualNoticeChecks = developer::setManualNoticeChecks,
                    onBatchDownloads = developer::setBatchDownloads,
                    onCheckNotices = { manualChecks++; R.string.updates_no_notices })
                else SettingsScreen(DebridState(), repository, onAppearance = {}, onDownloads = {}, onBack = {},
                    onAbout = { page = "about" }, developer = state, onDeveloperOptions = { page = "developer" })
            }
        }
        compose.runOnIdle {
            assertFalse(developer.state.value.enabled)
            assertTrue(developer.state.value.debridEnabled)
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Premium"))
        compose.onNodeWithText("Premium").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("About Mobilism Material"))
        compose.onNodeWithText("Developer options").assertDoesNotExist()
        compose.onNodeWithText("Open Mobilism links").assertDoesNotExist()
        compose.onNodeWithText("About Mobilism Material").performClick()
        repeat(9) { compose.onNodeWithContentDescription("Mobilism Material icon").performClick() }
        compose.runOnIdle { assertFalse(developer.state.value.enabled) }
        compose.onNodeWithContentDescription("Mobilism Material icon").performClick()
        compose.runOnIdle {
            val restored = org.mobilism.material.settings.DeveloperPreferencesStore(compose.activity).state.value
            assertTrue(restored.enabled)
            assertFalse(restored.verboseLogging)
            assertTrue(restored.debridEnabled)
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("About Mobilism Material"))
        val modeBounds = compose.onNodeWithText("Developer options").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val aboutBounds = compose.onNodeWithText("About Mobilism Material").fetchSemanticsNode().boundsInRoot
        assertTrue(modeBounds.top < aboutBounds.top)
        compose.onNodeWithText("Developer options").performClick()
        val screenshot = java.io.File(compose.activity.getExternalFilesDir(null), "screenshots/developer-options.png")
        screenshot.parentFile?.mkdirs()
        screenshot.outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        compose.onNodeWithText("Verbose logging").assertIsOff().performClick().assertIsOn()
        val gate = compose.activity.getString(R.string.dev_manual_notice_checks)
        val action = compose.activity.getString(R.string.updates_check_notices)
        compose.onNodeWithText(gate).performScrollTo().assertIsOff()
        compose.onNodeWithText(action).assertDoesNotExist()
        compose.onNodeWithText(gate).performClick()
        compose.runOnIdle {
            assertEquals(0, manualChecks)
            assertTrue(org.mobilism.material.settings.DeveloperPreferencesStore(compose.activity).state.value.manualNoticeChecks)
        }
        compose.onNodeWithText(action).performScrollTo().performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.updates_no_notices)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, manualChecks) }
        compose.onNodeWithText(gate).performClick()
        compose.onNodeWithText(action).assertDoesNotExist()
        compose.onNodeWithText(gate).performClick()
        compose.onNodeWithText("Experimental premium services").assertDoesNotExist()
        val batch = compose.activity.getString(R.string.dev_batch_downloads)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(batch))
        compose.onNodeWithText(batch).assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertTrue(org.mobilism.material.settings.DeveloperPreferencesStore(compose.activity).state.value.batchDownloads) }
        compose.onNodeWithText("Diagnostic logs").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Developer mode"))
        compose.onNodeWithText("Developer mode").assertIsOn().performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("About Mobilism Material"))
        compose.onNodeWithText("Developer options").assertDoesNotExist()
        compose.runOnIdle {
            val restored = org.mobilism.material.settings.DeveloperPreferencesStore(compose.activity).state.value
            assertFalse(restored.enabled)
            assertFalse(restored.verboseLogging)
            assertFalse(restored.manualNoticeChecks)
            assertFalse(restored.batchDownloads)
            assertTrue(restored.debridEnabled)
        }
        compose.onNodeWithText("About Mobilism Material").performClick()
        repeat(9) { compose.onNodeWithContentDescription("Mobilism Material icon").performClick() }
        compose.runOnIdle { assertFalse(developer.state.value.enabled) }
        compose.onNodeWithContentDescription("Mobilism Material icon").performClick()
        compose.runOnIdle {
            assertTrue(developer.state.value.enabled)
            assertTrue(developer.state.value.debridEnabled)
            developer.setDebridEnabled(false)
            developer.disable()
            val restored = org.mobilism.material.settings.DeveloperPreferencesStore(compose.activity).state.value
            assertFalse(restored.enabled)
            assertFalse(restored.debridEnabled)
        }
    }

    @Test fun opensAboutFromLastSettingsCardAndShowsPublishedReleaseNotes() {
        val repository = DebridRepository(compose.activity)
        val opened = mutableListOf<String>()
        val note = "Updated release notes from GitHub."
        val versions = mutableListOf<String>()
        compose.setContent {
            var about by remember { mutableStateOf(false) }
            MobilismTheme(reduceMotion = true) {
                if (about) CompositionLocalProvider(LocalChangelogLoader provides { version ->
                    versions += version
                    listOf(note)
                }) { AboutScreen(onBack = { about = false }, openRepository = { opened += it }) }
                else SettingsScreen(DebridState(), repository, onAppearance = {}, onDownloads = {}, onBack = {},
                    onAbout = { about = true })
            }
        }
        val summary = compose.activity.getString(R.string.settings_usage_summary)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(summary))
        val usageLayout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(summary, useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(usageLayout) }
        assertEquals(1, usageLayout.single().lineCount)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("About Mobilism Material"))
        compose.onAllNodesWithText("v${BuildConfig.VERSION_NAME}").assertCountEquals(1)
        val titleLayout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText("About Mobilism Material", useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(titleLayout) }
        assertEquals(1, titleLayout.single().lineCount)
        compose.onNodeWithText("About Mobilism Material").assertIsDisplayed().performClick()
        compose.onNodeWithText("Mobilism Material").assertIsDisplayed()
        compose.onNodeWithText("v${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        compose.onNodeWithText(BuildConfig.ABOUT_DESCRIPTION).assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(note))
        compose.onNodeWithText(note).assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("GitHub"))
        compose.onNodeWithText("GitHub").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf(REPOSITORY_URL), opened)
            assertEquals(listOf(BuildConfig.VERSION_NAME), versions)
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Settings").assertIsDisplayed()
    }
}
