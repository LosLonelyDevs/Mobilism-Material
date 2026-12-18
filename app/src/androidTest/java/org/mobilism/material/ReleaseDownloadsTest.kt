package org.mobilism.material

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mobilism.material.data.DebridState
import org.mobilism.material.data.Release
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.settings.DownloadPreferences
import org.mobilism.material.settings.ReleaseDisplayStore
import org.mobilism.material.ui.ReleaseScreen
import org.mobilism.material.ui.ReleaseState
import org.mobilism.material.ui.ForumFormattingOptions
import org.mobilism.material.ui.LocalForumFormatting

@RunWith(AndroidJUnit4::class)
class ReleaseDownloadsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val link = "https://files.example.org/package"
    private val release = Release(42, "Reader v3.4.2", "Uploader", null, 0, 0, 0,
        contentHtml = "<p>A description that stays on the release page.</p>" +
            "<b>Download Instructions:</b><br><b>arm64-v8a:</b><br>" +
            "<p>Password: reader</p><a href='$link'>Download</a>")

    @Test fun shortcutOpensGroupedLinksAndClosingKeepsThePagePosition() {
        compose.setContent { MobilismTheme(reduceMotion = true) { Page(release) } }
        val shortcut = compose.onNodeWithTag("open-downloads").assertIsDisplayed().assertContentDescriptionEquals("Downloads")
        compose.onAllNodesWithText("Downloads").assertCountEquals(1)
        compose.onNodeWithText("Downloads").assertHasClickAction()
        val before = shortcut.fetchSemanticsNode().boundsInRoot
        shortcut.performClick()
        compose.onNodeWithTag("release-downloads-sheet").assertIsDisplayed()
        compose.onNodeWithTag("download-resize").assertDoesNotExist()
        val inSheet = hasAnyAncestor(hasTestTag("release-downloads-sheet"))
        compose.onNode(hasText("arm64-v8a") and inSheet).assertIsDisplayed()
        compose.onNode(hasTestTag("download:$link") and inSheet).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Close downloads").performClick()
        compose.onNodeWithTag("release-downloads-sheet").assertDoesNotExist()
        org.junit.Assert.assertEquals(before, shortcut.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun releaseMenuGroupsPageIconsThenFollowAndHideAboveSortedActions() {
        var following by mutableStateOf(false)
        var largeText by mutableStateOf(false)
        var hidden: Long? = null
        val app = release.copy(section = org.mobilism.material.data.ContentSection.Apps)
        compose.setContent { MobilismTheme(reduceMotion = true) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, if (largeText) 1.5f else 1f)) {
                ReleaseScreen(ReleaseState(app, busy = false), DebridState(), DownloadPreferences(),
                    onBack = {}, onRetry = {}, onMoreComments = {}, watched = following, downloaded = false,
                    onWatch = { following = it }, onDownloaded = {}, onLike = {}, onActionMessageShown = {},
                    onCategories = {}, onHide = { hidden = it.id })
            }
        } }
        val like = compose.onNodeWithContentDescription("Thumbs up").fetchSemanticsNode().boundsInRoot
        val download = compose.onNodeWithTag("open-downloads").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val options = compose.onNodeWithContentDescription("Release options")
        org.junit.Assert.assertTrue(like.right < download.left && download.right < options.fetchSemanticsNode().boundsInRoot.left)
        fun select(label: String): Int {
            options.performClick()
            val icons = listOf("Find on page", "Copy release URL", "Open in browser").map {
                compose.onNodeWithText(it).assertDoesNotExist()
                compose.onNodeWithContentDescription(it).assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
            }
            org.junit.Assert.assertTrue(icons.zipWithNext().all { (a, b) -> a.right < b.left && a.top == b.top })
            fun bounds(name: String) = compose.onNodeWithText(name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val follow = bounds(label)
            val hide = bounds("Hide")
            org.junit.Assert.assertTrue(icons.first().bottom < follow.top)
            org.junit.Assert.assertTrue(follow.right < hide.left && follow.top == hide.top)
            org.junit.Assert.assertTrue(hide.bottom < bounds("Manage Categories").top)
            org.junit.Assert.assertTrue(bounds("Manage Categories").bottom < bounds("Mark as downloaded").top)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val text = layouts.single()
            org.junit.Assert.assertEquals(1, text.lineCount)
            org.junit.Assert.assertFalse(text.isLineEllipsized(0))
            org.junit.Assert.assertEquals(label.length, text.getLineEnd(0))
            compose.onNodeWithText(label).performClick()
            return text.size.height
        }
        val normalHeight = select("Follow")
        compose.runOnIdle { org.junit.Assert.assertTrue(following); largeText = true }
        org.junit.Assert.assertTrue(select("Unfollow") > normalHeight)
        compose.runOnIdle { org.junit.Assert.assertFalse(following); largeText = false }
        options.performClick()
        compose.onNodeWithContentDescription("Copy release URL").performTouchInput { longClick() }
        compose.onNodeWithText("Copy release URL").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy release URL").performClick()
        compose.onNodeWithText("Hide").assertDoesNotExist()
        options.performClick()
        compose.onNodeWithText("Hide").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(app.id, hidden) }
    }

    @Test fun releasesWithoutLinksHaveNoDownloadsShortcut() {
        compose.setContent { MobilismTheme(reduceMotion = true) {
            Page(release.copy(contentHtml = "<p>Description only.</p>"))
        } }
        compose.onNodeWithTag("open-downloads").assertDoesNotExist()
    }

    @Test fun overviewMovesInsideDescriptionAndToolbarOpensResizableDownloads() {
        var expanded by mutableStateOf(false)
        val sample = release.copy(section = org.mobilism.material.data.ContentSection.Apps)
        compose.setContent { MobilismTheme(reduceMotion = true) {
            Page(sample, expanded, { expanded = it }, overviewFirst = true)
        } }
        val subtitle = "A description that stays on the release page."
        val header = compose.onNodeWithText("Description")
        header.assertIsDisplayed().assert(hasText(subtitle))
        compose.onAllNodesWithText("Downloads").assertCountEquals(1)
        header.performClick()
        header.assert(!hasText(subtitle))
        compose.runOnIdle { org.junit.Assert.assertTrue(expanded) }
        header.performClick()
        header.assert(hasText(subtitle))
        compose.onNodeWithContentDescription("Release options").performClick()
        compose.onNodeWithText("Mark as downloaded").assertIsDisplayed().performClick()
        val open = compose.onNodeWithTag("open-downloads")
        open.assertContentDescriptionEquals("Downloads").performClick()
        val sheet = compose.onNodeWithTag("release-downloads-sheet").assertIsDisplayed()
        val start = sheet.fetchSemanticsNode().boundsInRoot.height
        fun resize(distance: Float): Float {
            compose.onNodeWithTag("download-resize").performTouchInput {
                down(center)
                advanceEventTime(800)
                moveBy(androidx.compose.ui.geometry.Offset.Zero)
                repeat(6) { moveBy(androidx.compose.ui.geometry.Offset(0f, distance / 6)) }
                up()
            }
            compose.waitForIdle()
            return sheet.fetchSemanticsNode().boundsInRoot.height
        }
        val larger = resize(-start * 0.25f)
        org.junit.Assert.assertTrue("Height $start to $larger", larger > start + 20)
        val smaller = resize(start * 0.4f)
        org.junit.Assert.assertTrue("Height $larger to $smaller", smaller < start - 20)
        compose.onNode(hasTestTag("download:$link") and hasAnyAncestor(hasTestTag("release-downloads-sheet")))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Close downloads").performClick()
        open.performClick()
        org.junit.Assert.assertEquals(smaller, sheet.fetchSemanticsNode().boundsInRoot.height, 2f)
    }

    @Test fun gotItDismissesTheTourAcrossAppRestarts() {
        val name = "downloads-tour-test-${System.nanoTime()}"
        val context = object : android.content.ContextWrapper(compose.activity) {
            override fun getSharedPreferences(file: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        try {
            val display = ReleaseDisplayStore(context)
            compose.setContent { MobilismTheme(reduceMotion = true) {
                val seen by display.downloadsTourSeen.collectAsState()
                Page(release, overviewFirst = true, dismissTour = if (seen) null else display::dismissDownloadsTour)
            } }
            compose.onNodeWithText("Got it").performClick()
            compose.onNodeWithText("Downloads moved here").assertDoesNotExist()
            compose.onNodeWithTag("release-downloads-sheet").assertDoesNotExist()
            org.junit.Assert.assertTrue(ReleaseDisplayStore(context).downloadsTourSeen.value)
        } finally {
            compose.activity.deleteSharedPreferences(name)
        }
    }

    @Test fun tourWaitsForDownloadsAndOnlyAppearsOnce() {
        val display = ReleaseDisplayStore(false) {}
        var current by mutableStateOf(release.copy(contentHtml = "<p>Description only.</p>"))
        var enabled by mutableStateOf(false)
        compose.setContent { MobilismTheme(reduceMotion = true) {
            val seen by display.downloadsTourSeen.collectAsState()
            Page(current, overviewFirst = enabled, dismissTour = if (seen) null else display::dismissDownloadsTour)
        } }
        val tour = compose.onNodeWithText("Downloads moved here")
        tour.assertDoesNotExist()
        compose.runOnIdle { current = release }
        tour.assertIsDisplayed()
        compose.onNodeWithTag("tour-downloads").performClick()
        compose.onNodeWithTag("release-downloads-sheet").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close downloads").performClick()
        compose.runOnIdle { enabled = true; current = release.copy(id = 99) }
        tour.assertDoesNotExist()
        compose.onNodeWithTag("open-downloads").assertIsDisplayed()
    }

    @Test fun styledReleaseUsesARegularChangelogNoteAndHeavierDownloadGroupTitle() {
        var styled by mutableStateOf(true)
        val sample = release.copy(contentHtml = "<p>What's new:</p><strong>No changelog</strong><br>" +
            "<b>Download Instructions:</b><br><b>arm64-v8a:</b><br><a href='$link'>Download</a><br>" +
            "Trouble downloading? Read <a href='${org.mobilism.material.data.DownloadHelp.URL}'>This</a>.")
        compose.setContent { MobilismTheme(reduceMotion = true) {
            CompositionLocalProvider(LocalForumFormatting provides ForumFormattingOptions(cleanUpReleaseText = styled),
                org.mobilism.material.ui.LocalDownloadHelpHandler provides {}) { Page(sample) }
        } }
        fun style(label: String): androidx.compose.ui.text.TextStyle {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single().layoutInput.style
        }
        val header = style("What's new")
        val note = style("No changelog")
        org.junit.Assert.assertTrue(note.fontSize.value < header.fontSize.value)
        org.junit.Assert.assertEquals(FontWeight.Normal, note.fontWeight)
        org.junit.Assert.assertEquals(FontWeight.SemiBold, style("arm64-v8a").fontWeight)
        fun helpToGroupGap() = compose.onNodeWithText("arm64-v8a", useUnmergedTree = true).getUnclippedBoundsInRoot().top -
            compose.onNodeWithTag("download-help-action").getUnclippedBoundsInRoot().bottom
        val styledGap = helpToGroupGap()
        compose.runOnIdle { styled = false }
        org.junit.Assert.assertNotEquals(FontWeight.SemiBold, style("arm64-v8a").fontWeight)
        org.junit.Assert.assertTrue(styledGap < helpToGroupGap())
    }

    @Test fun descriptionChoiceCarriesToTheNextReleaseAndCanBeExpandedAgain() {
        val display = ReleaseDisplayStore(true) {}
        var current by mutableStateOf(release)
        compose.setContent { MobilismTheme(reduceMotion = true) {
            val expanded by display.descriptionExpanded.collectAsState()
            Page(current, expanded, display::setDescriptionExpanded)
        } }
        compose.onNodeWithText("Description").performScrollTo().performClick()
        compose.onNodeWithText("Description").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.runOnIdle { current = release.copy(id = 43, title = "Reader v3.4.3") }
        compose.onNodeWithText("Description").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithText("Description").performClick()
        compose.onNodeWithText("Description").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    }

    @Composable private fun Page(item: Release, expanded: Boolean? = null, onExpanded: ((Boolean) -> Unit)? = null,
        overviewFirst: Boolean = false, dismissTour: (() -> Unit)? = null) {
        ReleaseScreen(ReleaseState(item, busy = false), DebridState(), DownloadPreferences(),
            onBack = {}, onRetry = {}, onMoreComments = {}, watched = false, downloaded = false,
            onWatch = {}, onDownloaded = {}, onLike = {}, onActionMessageShown = {},
            descriptionExpanded = expanded, onDescriptionExpanded = onExpanded, overviewFirst = overviewFirst,
            onDismissDownloadsTour = dismissTour)
    }
}
