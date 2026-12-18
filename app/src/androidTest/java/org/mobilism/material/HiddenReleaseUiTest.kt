package org.mobilism.material

import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.data.*
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.settings.DownloadPreferences
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.settings.LandingPage
import org.mobilism.material.settings.LandingPageStore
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

    @Test fun hiddenCardsSortByNameClearTheLightsAndUnhideOnlyTheirOwnRelease() {
        val repository = DebridRepository(compose.activity)
        val entries = listOf("Zebra", "atlas", "Compass").mapIndexed { index, name ->
            HiddenRelease(index.toLong(), ContentSection.Apps, name, null, false, null)
        }
        val hidden = mutableStateOf(entries)
        val lights = mutableStateOf(true)
        compose.setContent {
            MobilismTheme(reduceMotion = true) {
                HolidaySnowHost(lights.value, enabled = false) {
                    SettingsScreen(DebridState(), repository, {}, {}, {}, hidden = hidden.value,
                        onUnhide = { hidden.value = hidden.value - it })
                }
            }
        }
        compose.onNodeWithText("Hidden releases").performScrollTo().performClick()
        val strand = compose.onNodeWithTag("top-lights").getUnclippedBoundsInRoot()
        fun card(id: Int) = compose.onNodeWithTag("hidden-release-$id").assertIsDisplayed().getUnclippedBoundsInRoot()
        val first = card(1)
        assertTrue(first.top >= strand.bottom + 7.dp)
        assertTrue(first.bottom < card(2).top)
        assertTrue(card(2).bottom < card(0).top)
        compose.runOnIdle { lights.value = false }
        assertEquals(first.top, card(1).top)
        compose.onAllNodesWithText("Unhide").assertCountEquals(3)
        compose.onNode(hasText("Unhide") and hasAnyAncestor(hasTestTag("hidden-release-2"))).performClick()
        compose.onNodeWithText("Compass").assertDoesNotExist()
        compose.onNodeWithText("atlas").assertIsDisplayed()
        compose.onNodeWithText("Zebra").assertIsDisplayed()
        assertEquals(listOf(entries[0], entries[1]), hidden.value)
    }

    @Test fun filterSeriesFromOverflowAndRestoreFromSettings() {
        val context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("hidden-test-$name", mode)
        }
        context.getSharedPreferences("content-preferences", Context.MODE_PRIVATE).edit().clear().commit()
        val store = ContentPreferencesStore(context)
        val repository = DebridRepository(context)
        val settings = mutableStateOf(false)
        val image = File(context.cacheDir, "filtered-release-thumbnail.png")
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.MAGENTA)
        image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val release = Release(123, "Science - October 2026 (.PDF)", "", null, 0, 0, 0,
            section = ContentSection.Books, images = listOf(image.toURI().toString()))
        store.hide(HiddenRelease.from(release))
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
        compose.onNodeWithText(context.getString(R.string.hide_series)).performClick()
        val saved = ContentPreferencesStore(context).hidden.value
        assertTrue(saved.hides(release.copy(id = 124, title = "Science - November 2026 (.PDF)")))
        assertEquals(image.toURI().toString(), saved.single().thumbnail)
        compose.onNodeWithText(context.getString(R.string.hidden_releases)).performScrollTo().performClick()
        val label = compose.onNodeWithText("Science").assertIsDisplayed()
        val artwork = compose.onNodeWithTag("filtered-artwork-123").assertIsDisplayed()
        assertTrue(artwork.fetchSemanticsNode().boundsInRoot.right <= label.fetchSemanticsNode().boundsInRoot.left)
        compose.waitUntil(5_000) {
            val pixels = artwork.captureToImage().toPixelMap()
            pixels[pixels.width / 2, pixels.height / 2] == Color.Magenta
        }
        compose.onNodeWithText(context.getString(R.string.unhide_release)).performClick()
        compose.onNodeWithText(context.getString(R.string.hidden_releases)).assertDoesNotExist()
        assertTrue(ContentPreferencesStore(context).hidden.value.isEmpty())
        image.delete()
    }

    @Test fun filteredAppStaysSearchableAfterBrowsingLatestAndTop() {
        val app = Instrumentation.newApplication(MobilismApplication::class.java, compose.activity.applicationContext) as MobilismApplication
        val context = object : ContextWrapper(compose.activity) {
            override fun getApplicationContext(): Context = app
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("filter-search-test-$name", mode)
        }
        val target = Release(991, "Test Atlas v2.0", "", null, 0, 0, 0, section = ContentSection.Apps)
        val other = target.copy(id = 992, title = "Test Calendar")
        val repository = object : MobilismRepository by DefaultMobilismRepository(context) {
            override val auth = MutableStateFlow<AuthState>(AuthState.SignedIn("fixture"))
            override suspend fun restoreSession() {}
            override suspend fun categories(section: ContentSection) = emptyList<ReleaseCategory>()
            override suspend fun releases(section: ContentSection, order: FeedOrder, page: Int, filters: FeedFilters, fresh: Boolean) =
                ReleasePage(listOf(target, other), false)
            override suspend fun search(query: String, scope: SearchScope, page: Int, filters: FeedFilters) =
                ReleasePage(listOf(target).filter { it.title.contains(query, ignoreCase = true) }, false)
        }
        ContentPreferencesStore(context).hide(HiddenRelease.from(target.copy(id = 990, title = "Test Atlas v1.0")))
        LandingPageStore(context).select(LandingPage(ContentSection.Apps, FeedOrder.Latest))
        compose.setContent {
            viewModel<MobilismViewModel>(factory = viewModelFactory {
                initializer { MobilismViewModel(context, repository, AppearanceStore(context), DebridRepository(context), AppLibraryStore(context)) }
            })
            CompositionLocalProvider(LocalContext provides context) {
                MobilismTheme(reduceMotion = true) { MobilismApp(app) }
            }
        }
        val gotIt = compose.onAllNodesWithText(context.getString(R.string.changelog_got_it))
        if (gotIt.fetchSemanticsNodes().isNotEmpty()) gotIt.onFirst().performClick()
        for (tab in listOf(R.string.browse_tab_latest, R.string.browse_tab_top)) {
            compose.onNodeWithText(context.getString(tab)).performClick()
            compose.onNodeWithTag("release-992").assertIsDisplayed()
            compose.onNodeWithTag("release-991").assertDoesNotExist()
        }
        compose.onNodeWithContentDescription(context.getString(R.string.feed_search)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Test Atlas")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithTag("release-991").assertIsDisplayed().assertHasClickAction()
    }
}
