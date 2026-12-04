package org.mobilism.material

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.data.*
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.settings.DownloadPreferences
import org.mobilism.material.ui.*

class HiddenReleaseUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun chipOverflowFadesOnlyWhereScrollingIsAvailable() {
        compose.setContent {
            Box(Modifier.size(96.dp, 48.dp).background(Color.Black).testTag("viewport").scrollCategoryChips()) {
                Box(Modifier.size(180.dp, 48.dp).background(Color.White))
            }
        }
        val viewport = compose.onNodeWithTag("viewport")
        fun edges(): Pair<Float, Float> {
            val pixels = viewport.captureToImage().toPixelMap()
            return pixels[1, pixels.height / 2].red to pixels[pixels.width - 2, pixels.height / 2].red
        }
        val start = edges()
        assertTrue(start.first > 0.95f && start.second < 0.3f)
        viewport.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        val end = edges()
        assertTrue(end.first < 0.3f && end.second > 0.95f)
    }

    @Test fun hideSeriesFromOverflowAndRestoreFromSettings() {
        val context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("hidden-test-$name", mode)
        }
        context.getSharedPreferences("content-preferences", Context.MODE_PRIVATE).edit().clear().commit()
        val store = ContentPreferencesStore(context)
        val repository = DebridRepository(context)
        val settings = mutableStateOf(false)
        val release = Release(123, "Science - October 2026 (.PDF)", "", null, 0, 0, 0, section = ContentSection.Books)
        compose.setContent {
            val hidden by store.hidden.collectAsState()
            MobilismTheme(reduceMotion = true) {
                if (settings.value) SettingsScreen(DebridState(), repository, {}, {}, {}, hidden = hidden, onUnhide = store::unhide)
                else ReleaseScreen(ReleaseState(release, busy = false), DebridState(), DownloadPreferences(),
                    onBack = {}, onRetry = {}, onMoreComments = {}, watched = false, downloaded = false,
                    onWatch = {}, onDownloaded = {}, onLike = {}, onActionMessageShown = {},
                    onHide = { store.hide(it); settings.value = true })
            }
        }
        compose.onNodeWithContentDescription("Release options").performClick()
        compose.onNodeWithText("Hide Series").performClick()
        assertTrue(ContentPreferencesStore(context).hidden.value.hides(release.copy(id = 124, title = "Science - November 2026 (.PDF)")))
        compose.onNodeWithText("Hidden releases").performScrollTo().performClick()
        compose.onNodeWithText("Science").assertIsDisplayed()
        compose.onNodeWithText("Unhide").performClick()
        compose.onNodeWithText("Hidden releases").assertDoesNotExist()
        assertTrue(ContentPreferencesStore(context).hidden.value.isEmpty())
    }
}
