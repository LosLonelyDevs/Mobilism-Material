package org.mobilism.material.ui

import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.webkit.ProfileStore
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
import org.mobilism.material.data.DefaultMobilismRepository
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

    @Test fun thanksUseTheIsolatedForumSessionAndUpdateAfterConfirmedReactions() {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("https://forum.mobilism.org/viewtopic.php?t=42", request.url.toString())
            assertNull(request.header("X-Auth-Token"))
            assertTrue(request.header("Cookie").orEmpty().contains("fixture=active"))
            requests.incrementAndGet()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("""
                <h2 class="topic-title"><a href="viewtopic.php?t=42">Test</a></h2>
                <div class="post" id="p99"><div class="postbody">
                <span id="thanks_creators_list"><a id="thanks_creator_link">Member</a></span>
                <span id="thanks_describe">and 35 others thanked the author</span>
                </div></div>
            """.toResponseBody()).build()
        }.build()
        val session = ThanksSession(DefaultMobilismRepository(compose.activity, client = client))
        val liked = mutableStateOf(false)
        compose.setContent { MobilismTheme {
            CompositionLocalProvider(LocalThanksSession provides session) { ReleaseThanksLabel(42, liked.value) }
        } }
        compose.onNodeWithText(compose.activity.getString(R.string.thanks_show)).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, requests.get())
            val profile = ProfileStore.getInstance().getOrCreateProfile("topic-" + java.util.UUID.randomUUID())
            profile.cookieManager.setCookie("https://forum.mobilism.org/", "fixture=active; Secure")
            session.connect(profile)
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
        compose.runOnIdle { assertEquals(1, requests.get()); session.clear() }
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
