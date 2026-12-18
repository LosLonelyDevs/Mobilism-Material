package org.mobilism.material

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mobilism.material.data.*
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.following.FollowCheckState
import org.mobilism.material.following.FollowPreferences
import org.mobilism.material.following.FollowingNotifications
import org.mobilism.material.following.FollowingPreferences
import org.mobilism.material.ui.*

@RunWith(AndroidJUnit4::class)
class InstalledLibraryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun downloadHistorySearchesNamesAndSortsKnownDatesBeforeLegacyEntries() {
        val store = AppLibraryStore(compose.activity)
        val base = Release(1, "Alpha v2.0", "", null, 1, 0, 0, section = ContentSection.Apps)
        val entries = listOf(LibraryEntry(base, downloaded = true, downloadedAt = 86400000L),
            LibraryEntry(base.copy(id = 2, title = "Zulu v1.0"), downloaded = true, downloadedAt = 172800000L),
            LibraryEntry(base.copy(id = 3, title = "Bravo v3.0"), downloaded = true))
        compose.setContent { MobilismTheme(reduceMotion = true) {
            LibraryScreen(entries, InstalledState(), store, {}, {}, {}, {}, false, { InstalledReleaseCatalog() },
                LibraryTab.Downloaded, {}) {}
        } }
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("Zulu") < top("Alpha") && top("Alpha") < top("Bravo"))
        compose.onNodeWithText("Download date unavailable").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sort downloads").performClick()
        compose.onNodeWithText("App name (A to Z)").performClick()
        assertTrue(top("Alpha") < top("Bravo") && top("Bravo") < top("Zulu"))
        compose.onNode(hasSetTextAction()).performTextInput("ULu")
        compose.onNodeWithText("Zulu").assertIsDisplayed()
        compose.onNodeWithText("Alpha").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("v1.0")
        compose.onNodeWithText("No matching apps").assertIsDisplayed()
    }

    @Test fun linkedAppsSkipSearchCachedMatchesOpenDirectlyAndTheFilterStaysVisible() {
        val store = AppLibraryStore(object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("installed-fixture-$name", mode)
        })
        val watched = Release(9, "Fixture v1", "", null, 1, 0, 0, section = ContentSection.Apps)
        store.watch(watched, true)
        store.linkPackage(9, "org.local.1")
        store.watch(watched.copy(id = 10, title = "App 04 v1.0", storePackage = "org.local.4"), true)
        val apps = (1..30).map { i -> InstalledApp("org.local.$i", "App ${i.toString().padStart(2, '0')}", "1",
            ColorDrawable(Color.BLUE), i == 30) }
        val searched = mutableListOf<String>()
        val opened = mutableListOf<Long>()
        var reads = 0
        val preferences = FollowingPreferences(compose.activity)
        val notifications = FollowingNotifications(compose.activity)
        compose.setContent { MobilismTheme(reduceMotion = true) {
            val library by store.state.collectAsState()
            var tab by rememberSaveable { mutableStateOf(LibraryTab.Installed) }
            LibraryScreen(library, InstalledState(apps), store, {}, { searched += it }, { opened += it }, {}, false, {
                reads++
                InstalledReleaseCatalog(listOf(CachedInstalledRelease(7, "Different store name", "2.3", "org.local.2")))
            }, tab, { tab = it }) { snackbar ->
                FollowingScreen(library, emptyList(), FollowCheckState(), null, FollowPreferences(), preferences,
                    notifications, store, {}, {}, { _, _ -> }, {}, snackbar)
            }
        } }
        compose.onNodeWithText("App 01").assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithText("App 04").assertIsNotEnabled()
        compose.onNodeWithText("App 02").performClick()
        compose.runOnIdle { assertEquals(listOf(7L), opened); assertTrue(searched.isEmpty()) }
        compose.onNodeWithText("App 03").performClick()
        compose.runOnIdle { assertEquals(listOf("App 03"), searched) }
        compose.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToIndex(22)
        compose.onNode(hasSetTextAction()).assertIsDisplayed().performTextInput("App 29")
        compose.onNodeWithText("org.local.29").assertIsDisplayed()
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.library_clear_filter)).performClick()
        compose.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToIndex(20)
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.library_back_to_top)).performClick()
        compose.onNodeWithText("App 01").assertIsDisplayed()
        fun selectFilter(label: String) {
            compose.onNodeWithContentDescription("Installed app filters").performClick()
            compose.onNodeWithText(label).performClick()
        }
        selectFilter("Tracked only")
        compose.onNodeWithText("App 01").assertIsDisplayed()
        compose.onNodeWithText("App 04").assertIsDisplayed()
        compose.onNodeWithText("App 02").assertDoesNotExist()
        selectFilter("System apps only")
        compose.onNodeWithText("No matching apps").assertIsDisplayed()
        selectFilter("Untracked only")
        compose.onNodeWithText("App 30").assertIsDisplayed()
        selectFilter("All app types")
        compose.onNode(hasSetTextAction()).performTextInput("org.local.2")
        compose.onNodeWithText("App 02").assertIsDisplayed()
        compose.onNodeWithText("App 01").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, reads); assertEquals(1, searched.size) }
        compose.onNodeWithText("Following").performClick().assertIsSelected()
        compose.onNodeWithText("Update checks").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("Fixture")
        compose.onNodeWithText("Downloaded").performClick().assertIsSelected()
        compose.onNodeWithText("Following").performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("Fixture")
        compose.onNodeWithText("Installed").performClick().assertIsSelected()
        compose.onNode(hasSetTextAction()).assertTextContains("org.local.2")
    }
}
