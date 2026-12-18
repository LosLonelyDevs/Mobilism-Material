package org.mobilism.material

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.data.ApiRequestLimits
import org.mobilism.material.data.AppLibraryStore
import org.mobilism.material.data.LibraryEntry
import org.mobilism.material.data.InstalledVersion
import org.mobilism.material.data.Release
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.following.*
import org.mobilism.material.ui.FollowingError
import org.mobilism.material.ui.FollowingScreen
import org.mobilism.material.ui.ScreenError

class FollowingScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun checkmarkAcknowledgesOnlyTheDisplayedVersion() {
        val activity = compose.activity
        val library = AppLibraryStore(activity)
        val release = Release(648180400L, "Example Tools v13.2 build 49", "", null, 10, 0, 0,
            storePackage = "test.example.tools")
        val installed = listOf(InstalledVersion("test.example.tools", "Example Tools", "1.3.2", 49))
        library.watch(release, true)
        try {
            compose.setContent {
                val entries by library.state.collectAsState()
                MobilismTheme(reduceMotion = true) {
                    FollowingScreen(entries.filter { it.release.id == release.id }, installed, FollowCheckState(), null,
                        FollowPreferences(), FollowingPreferences(activity), FollowingNotifications(activity), library,
                        {}, {}, { _, _ -> }, {}, SnackbarHostState())
                }
            }
            compose.onNodeWithText("View update").assertExists()
            compose.onNodeWithContentDescription("I have this version").performScrollTo().performClick()
            compose.onNodeWithText("View update").assertDoesNotExist()
            compose.onNodeWithContentDescription("I have this version").assertDoesNotExist()
            compose.onNodeWithText("Installed: 1.3.2 (build 49)").assertExists()
            val saved = AppLibraryStore(activity).state.value.single { it.release.id == release.id }
            assertEquals(release.id, saved.acknowledged?.id)
        } finally {
            library.watch(release, false)
        }
    }

    @Test fun searchAndUpdateFilterUseInstalledVersionAndIntervalSelectionPersists() {
        val activity = compose.activity
        val settings = FollowingPreferences(activity)
        val original = settings.state.value.intervalHours
        val library = AppLibraryStore(activity)
        val notifications = FollowingNotifications(activity)
        val entries = listOf("Reader v1.0", "Camera v2.0").mapIndexed { index, title ->
            val release = Release(index.toLong() + 1, title, "Sample", null, 0, 0, 0,
                storePackage = if (index == 0) "fixture.reader" else "fixture.camera")
            LibraryEntry(release, watched = true, latest = if (index == 0) release.copy(id = 3, title = "Reader v3.0") else null)
        }
        var refreshes = 0
        val snackbar = SnackbarHostState()
        try {
            settings.interval(0)
            compose.setContent {
                val preferences by settings.state.collectAsState()
                MobilismTheme(reduceMotion = true) {
                    FollowingScreen(entries, listOf(InstalledVersion("fixture.reader", "Reader", "2.0", 20)), FollowCheckState(), null, preferences, settings, notifications,
                        library, onRefresh = { refreshes++ }, onCheck = { error("Filter triggered a check") },
                        onLink = { _, _ -> }, onRelease = {}, snackbar = snackbar)
                }
            }
            compose.onNodeWithText("Automatic").performClick()
            compose.onNodeWithText("Every 6 hours").performClick()
            compose.onNodeWithText("6 hours").assertIsDisplayed()
            compose.runOnIdle { assertEquals(6L, FollowingPreferences(activity).state.value.intervalHours) }
            val baseline = compose.runOnIdle { refreshes }
            val field = compose.onNodeWithText(activity.getString(R.string.follow_filter))
            field.performTextInput("  REad ")
            compose.onNodeWithText("Reader").assertExists()
            compose.onNodeWithText("Camera").assertDoesNotExist()
            field.performTextReplacement("v1.0")
            compose.onNodeWithText(activity.getString(R.string.follow_no_matches)).assertExists()
            field.performTextClearance()
            compose.onNodeWithText("Camera").assertExists()
            compose.onNodeWithContentDescription("Following filters").performClick()
            compose.onNodeWithText("Update available").performClick()
            compose.onNodeWithText("Camera").assertDoesNotExist()
            compose.onNodeWithText("Installed: 2.0 (build 20)").assertExists()
            compose.onNodeWithText("Latest: v3.0").assertExists()
            compose.onNodeWithText("View update").assertExists()
            field.performTextInput("Camera")
            compose.onNodeWithText(activity.getString(R.string.follow_no_matches)).assertExists()
            compose.runOnIdle { assertEquals(baseline, refreshes) }
        } finally {
            settings.interval(original)
        }
    }

    @Test fun updateCardHasNoManualButtonAndPullRespectsRemoteSwitch() {
        val activity = compose.activity
        val settings = FollowingPreferences(activity)
        val notifications = FollowingNotifications(activity)
        val library = AppLibraryStore(activity)
        val entry = LibraryEntry(Release(1, "Reader v1.0", "Sample", null, 0, 0, 0), watched = true)
        var pullEnabled by mutableStateOf(false)
        var check by mutableStateOf(FollowCheckState())
        var failure by mutableStateOf<FollowingError?>(null)
        var localRefreshes = 0
        val snackbar = SnackbarHostState()
        var calls = 0
        compose.setContent {
            MobilismTheme(reduceMotion = true) {
                FollowingScreen(listOf(entry), emptyList(), check, failure, FollowPreferences(intervalHours = 6),
                    settings, notifications, library, onRefresh = { localRefreshes++ }, onCheck = {
                        calls++
                        check = FollowCheckState(busy = true, total = 1)
                    }, onLink = { _, _ -> }, onRelease = {}, snackbar = snackbar,
                    limits = ApiRequestLimits.Defaults.copy(followPullToRefreshEnabled = pullEnabled))
            }
        }
        compose.onNodeWithText("6 hours").assertIsDisplayed()
        compose.onNodeWithText("Check now").assertDoesNotExist()
        compose.onNodeWithText("Android may delay", substring = true).assertDoesNotExist()
        compose.onNodeWithText("One alert per version", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Follow as many apps", substring = true).assertDoesNotExist()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(0, calls); pullEnabled = true }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("6 hours").assertIsDisplayed()
        compose.onNodeWithTag("feed-refresh-indicator").assertDoesNotExist()
        val beforeRetry = compose.runOnIdle {
            assertEquals(0, calls)
            failure = FollowingError(ScreenError("Fixture error"), fromManualCheck = false)
            localRefreshes
        }
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle {
            assertEquals(0, calls)
            assertEquals(beforeRetry + 1, localRefreshes)
            failure = null
        }
        list.performTouchInput { swipeDown() }
        if (BuildConfig.DAILY_USAGE_ENDPOINT.isNotBlank()) {
            compose.onNodeWithText("Checking 0 of 1…").assertIsDisplayed()
            compose.runOnIdle { assertEquals(1, calls) }
        } else {
            compose.runOnIdle { assertEquals(0, calls) }
        }
    }
}
