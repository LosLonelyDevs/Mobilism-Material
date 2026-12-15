package org.mobilism.material.ui

import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import kotlinx.coroutines.flow.MutableStateFlow
import org.mobilism.material.R
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.webkit.CookieManager
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.designsystem.MobilismTheme

class TopicAccessTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun thanksStayHiddenUntilConnectedAndUpdateAfterConfirmedReactions() {
        val connected = MutableStateFlow(false)
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val session = ThanksSession(connected) { requests.incrementAndGet(); 36L }
        val liked = mutableStateOf(false)
        compose.setContent { MobilismTheme {
            CompositionLocalProvider(LocalThanksSession provides session) { ReleaseThanksLabel(42, liked.value) }
        } }
        compose.onAllNodesWithText("Show thanks").assertCountEquals(0)
        compose.onAllNodesWithText("thanks", substring = true).assertCountEquals(0)
        compose.runOnIdle {
            assertEquals(0, requests.get())
            connected.value = true
        }
        fun expect(total: Int) {
            val label = compose.activity.getString(R.string.thanks_total, total)
            compose.waitUntil(15_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        expect(36)
        compose.runOnIdle { liked.value = true }
        expect(37)
        compose.runOnIdle { liked.value = false }
        expect(36)
        compose.runOnIdle { assertEquals(1, requests.get()); connected.value = false }
        compose.onAllNodesWithText("thanks", substring = true).assertCountEquals(0)
    }

    @Test fun loginStaysPrivateAndTheTopicClosesTheDialog() {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
        val url = "https://forum.mobilism.org/viewtopic.php?f=1279&t=6473157"
        val visible = mutableStateOf(true)
        lateinit var browser: WebView
        lateinit var profile: String
        lateinit var cookies: CookieManager
        var reads = 0
        compose.setContent {
            MobilismTheme {
                if (visible.value) ForumAccessVerification(url, onRead = {
                    reads++
                    it.contains("Suggestions")
                }, onDismiss = { visible.value = false }, topicLogin = true, load = { view, target ->
                    browser = view
                    profile = WebViewCompat.getProfile(view).name
                    cookies = WebViewCompat.getProfile(view).cookieManager
                    cookies.setCookie(url, "fixture=active; Secure")
                    view.loadDataWithBaseURL(target, "<input type=password><div class=postbody><div class=content>Login</div></div>", "text/html", "UTF-8", target)
                })
            }
        }
        compose.waitUntil(30_000) { compose.runOnIdle { browser.progress == 100 } }
        compose.runOnIdle {
            assertTrue(profile.startsWith("topic-"))
            assertTrue(cookies.getCookie(url).orEmpty().contains("fixture=active"))
            assertEquals(0, reads)
            browser.loadDataWithBaseURL(url, "<div class=postbody><div class=content>Suggestions</div></div>", "text/html", "UTF-8", url)
        }
        compose.waitUntil(10_000) { !visible.value }
        compose.runOnIdle {
            assertEquals(1, reads)
            assertFalse(cookies.getCookie(url).orEmpty().contains("fixture=active"))
        }
    }
}
