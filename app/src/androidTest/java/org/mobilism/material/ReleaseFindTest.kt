package org.mobilism.material

import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.URLSpan
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.core.view.descendants
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mobilism.material.data.DebridState
import org.mobilism.material.data.Release
import org.mobilism.material.data.ReleaseComment
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.settings.DownloadPreferences
import org.mobilism.material.ui.*

// The Compose test rule intercepts the platform text input session.
@RunWith(AndroidJUnit4::class)
class ReleaseFindKeyboardTest {
    @Test fun opensKeyboardAfterMenuDismissal() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        org.junit.Assume.assumeTrue(context.resources.configuration.keyboard == android.content.res.Configuration.KEYBOARD_NOKEYS ||
            android.provider.Settings.Secure.getInt(context.contentResolver, "show_ime_with_hard_keyboard", 0) == 1)
        val device = UiDevice.getInstance(instrumentation)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val item = Release(42, "Reader", "Publisher", null, 0, 0, 0, contentHtml = "<p>Release details</p>")
                activity.setContent {
                    MobilismTheme {
                        ReleaseScreen(ReleaseState(item, busy = false), DebridState(), DownloadPreferences(),
                            onBack = {}, onRetry = {}, onMoreComments = {}, watched = false, downloaded = false,
                            onWatch = {}, onDownloaded = {}, onLike = {}, onActionMessageShown = {})
                    }
                }
            }
            checkNotNull(device.wait(Until.findObject(By.desc("Release options")), 8000)).click()
            checkNotNull(device.wait(Until.findObject(By.desc("Find on page")), 8000)).click()
            val deadline = android.os.SystemClock.elapsedRealtime() + 8000
            var visible = false
            while (!visible && android.os.SystemClock.elapsedRealtime() < deadline) {
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    visible = ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                }
                if (!visible) android.os.SystemClock.sleep(100)
            }
            assertTrue("Keyboard should open without a second tap", visible)
        }
    }
}

@RunWith(AndroidJUnit4::class)
class ReleaseFindTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var activeColor = 0
    private val field get() = compose.onNode(hasSetTextAction())
    private val bodies get() = (compose.activity.window.decorView as ViewGroup).descendants.filterIsInstance<TextView>()
    private fun open(html: String, comments: List<ReleaseComment> = emptyList(), large: Boolean = false,
        cleanUp: Boolean = true) {
        val release = Release(41, "Reader v2.0", "Publisher", null, 0, 0, 0, contentHtml = html)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, if (large) 1.5f else 1f),
                LocalForumFormatting provides ForumFormattingOptions(cleanUpReleaseText = cleanUp)
            ) {
                MobilismTheme(reduceMotion = true) {
                    activeColor = androidx.compose.material3.MaterialTheme.colorScheme.primary.toArgb()
                    ReleaseScreen(ReleaseState(release, busy = false, comments = CommentsState(comments, canLoadMore = false)),
                        DebridState(), DownloadPreferences(), onBack = {}, onRetry = {}, onMoreComments = {},
                        watched = false, downloaded = false, onWatch = {}, onDownloaded = {}, onLike = {},
                        onActionMessageShown = {}, descriptionExpanded = false.takeIf { cleanUp }, overviewFirst = cleanUp)
                }
            }
        }
        compose.onNodeWithContentDescription("Release options").performClick()
        compose.onNodeWithContentDescription("Find on page").performClick()
        field.assertIsFocused()
    }

    private fun position(index: Int, count: Int) {
        val label = "Match $index of $count"
        compose.waitUntil(8_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(label).assertIsDisplayed()
    }

    private fun checkVisibleLine(marker: String) {
        val viewport = compose.onNodeWithTag("release-content").fetchSemanticsNode().boundsInWindow
        compose.runOnIdle {
            val view = bodies.first { marker in it.text }
            val text = view.text as Spanned
            val matches = text.getSpans(0, text.length, BackgroundColorSpan::class.java)
            val active = matches.single { it.backgroundColor == activeColor }
            val offset = text.getSpanStart(active)
            assertTrue(text.toString().startsWith(marker, offset, ignoreCase = true))
            val line = view.layout.getLineForOffset(offset)
            val location = IntArray(2)
            view.getLocationInWindow(location)
            val top = location[1] + view.totalPaddingTop + view.layout.getLineTop(line)
            val bottom = location[1] + view.totalPaddingTop + view.layout.getLineBottom(line)
            assertTrue("Line $top..$bottom outside $viewport", top >= viewport.top - 2 && bottom <= viewport.bottom + 2)
        }
    }

    @Test fun cyclesThroughLongFormattedNotesAndKeepsLinksAndOverview() {
        open("<p>Need<b>le</b> first &amp; <a href='https://example.org/needle'>needle second</a></p>" +
            "<p>Paragraph of release details.</p>".repeat(80) + "<p>NEEDLE third</p>" +
            "<p><b>What's new</b></p><p>Needle fourth</p>")
        field.performTextInput("needle")
        position(1, 4)
        checkVisibleLine("Needle first")
        compose.runOnIdle {
            val text = bodies.first { "Needle first" in it.text }.text as Spanned
            assertEquals(3, text.getSpans(0, text.length, BackgroundColorSpan::class.java).size)
            assertEquals(1, text.getSpans(0, text.length, URLSpan::class.java).size)
        }
        val previous = compose.onNodeWithContentDescription("Previous match")
        previous.performClick()
        position(4, 4)
        checkVisibleLine("Needle fourth")
        previous.performClick()
        position(3, 4)
        checkVisibleLine("NEEDLE third")
        field.performImeAction()
        position(4, 4)
        compose.onNodeWithContentDescription("Next match").performClick()
        position(1, 4)
        checkVisibleLine("Needle first")
        compose.onNodeWithContentDescription("Close").performClick()
        field.assertDoesNotExist()
        compose.onNodeWithTag("release-content").performScrollToIndex(0)
        compose.onNodeWithText("Description").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    }

    @Test fun searchesDownloadNotesWithoutOverviewOrCleanup() {
        open("<p>Details</p><b>Download Instructions:</b><br><b>arm64-v8a:</b><br>" +
            "<p>Password: reader</p><a href='https://files.example.org/package'>Download</a>", cleanUp = false)
        field.performTextInput("password")
        position(1, 1)
        checkVisibleLine("Password")
    }

    @Test fun searchesTitleAndLoadedCommentsAndResetsOnQueryChangeAtLargeText() {
        open("<p>A short description</p>", listOf(ReleaseComment(99, "Guest", null, 0, "Reader comment")), large = true)
        field.performTextInput("reader")
        position(1, 2)
        compose.onNodeWithContentDescription("Next match").assertIsDisplayed().performClick()
        position(2, 2)
        checkVisibleLine("Reader comment")
        field.performTextReplacement("missing")
        compose.onNodeWithContentDescription("No matches").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next match").assertIsNotEnabled()
        field.performTextReplacement("comment")
        position(1, 1)
        field.performTextClearance()
        compose.onNodeWithContentDescription("Previous match").assertDoesNotExist()
    }
}
