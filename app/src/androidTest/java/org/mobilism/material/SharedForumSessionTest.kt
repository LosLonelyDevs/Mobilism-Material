package org.mobilism.material

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.mobilism.material.data.*

class SharedForumSessionTest {
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("shared-login-$name", mode)
    }
    private var forumLogins = 0
    private var blocked = false
    private var expire = false
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val response = Response.Builder().request(request).code(200).message("Fixture").protocol(Protocol.HTTP_1_1)
        val cookies = request.header("Cookie").orEmpty()
        val html = when {
            request.url.host == "app.mobilism.org" -> {
                assertFalse(cookies.contains("test_sid"))
                """{"access_token":"sample-api","id":7}"""
            }
            else -> {
                assertNull(request.header("X-Auth-Token"))
                assertEquals("forum.mobilism.org", request.url.host)
                when (request.url.encodedPath) {
                    "/ucp.php" -> when {
                        blocked -> {
                            response.code(403).header("cf-mitigated", "challenge")
                            "<html>Verify</html>"
                        }
                        request.method == "GET" -> {
                            assertFalse(cookies.contains("test_sid=member"))
                            response.addHeader("Set-Cookie", "test_sid=guest; Secure; Path=/")
                            """<form id="login" method="post" action="./ucp.php?mode=login&amp;sid=temp">
                                <input name="password" type="password"><input type="hidden" name="sid" value="temp">
                                <input type="checkbox" name="autologin"><button name="login" value="Login"></button></form>"""
                        }
                        else -> {
                            forumLogins++
                            assertTrue(cookies.contains("test_sid=guest"))
                            val body = requireNotNull(request.body)
                            assertTrue(body.isOneShot())
                            val fields = Buffer().also(body::writeTo).readUtf8()
                            assertTrue(fields.contains("username=Reader") && fields.contains("password=sample-password"))
                            assertTrue(fields.contains("sid=temp") && fields.contains("autologin=on"))
                            response.code(303).header("Location", "/index.php")
                                .addHeader("Set-Cookie", "test_u=7; Secure; Path=/")
                                .addHeader("Set-Cookie", "test_sid=member; Secure; HttpOnly; Path=/")
                            ""
                        }
                    }
                    "/viewtopic.php" -> {
                        assertTrue(cookies.contains("test_sid=member"))
                        if (expire) response.addHeader("Set-Cookie", "test_u=1; Secure; Path=/")
                        """<h2 class="topic-title"><a href="./viewtopic.php?f=1279&amp;t=42">Suggestions</a></h2>
                            <div id="p123" class="post"><div class="postbody"><div class="content">Read me</div>
                            <span id="thanks_creators_list"><a id="thanks_creator_link">A</a></span></div></div>"""
                    }
                    "/posting.php" -> {
                        assertEquals("GET", request.method)
                        assertTrue(cookies.contains("test_sid=member"))
                        """<form method="post" action="/posting.php?mode=edit&amp;p=123">
                            <textarea name="message">Original</textarea><input type="submit" name="post" value="Submit"></form>"""
                    }
                    else -> error("Unexpected forum endpoint")
                }
            }
        }
        response.body(html.toResponseBody()).build()
    }.build()

    private fun repository() = DefaultMobilismRepository(context, client = client, connectForumOnSignIn = true)

    @Test fun oneLoginSurvivesRestoreAndServesAllThreeFeatures() = runBlocking {
        val initial = repository()
        initial.signIn("Reader", "sample-password")
        assertEquals(true, initial.forumConnected?.value)
        val stored = context.getSharedPreferences("material-session", 0).all.toString()
        assertFalse(stored.contains("member") || stored.contains("sample-password") || stored.contains("sample-api"))
        val restored = repository()
        restored.restoreSession()
        assertEquals(1L, restored.thanks(42))
        val topic = restored.openTopic(42, 1279) as TopicContent.Forum
        assertEquals("Suggestions", topic.discussion.topic.title)
        val form = restored.commentGateway.load(ForumCommentTarget(42, 123, ForumCommentAction.Edit, 428), "Reader")
        assertEquals("Original", form.source)
        assertFalse(form.needsLogin)
        assertEquals(1, forumLogins)
        expire = true
        restored.thanks(42)
        assertEquals(false, repository().apply { restoreSession() }.forumConnected?.value)
        restored.signOut()
        assertNull(repository().apply { restoreSession() }.forumConnected)
    }

    @Test fun blockedForumKeepsApiLoginAndBrowserFallbackIsAccountBound() = runBlocking {
        blocked = true
        val repo = repository()
        repo.signIn("Reader", "sample-password")
        val owner = repo.auth.value
        assertTrue(owner is AuthState.SignedIn)
        assertNull(repo.thanks(42))
        assertFalse(repo.connectBrowser(owner, "test_u=8; test_sid=member"))
        assertTrue(repo.connectBrowser(owner, "test_u=7; test_sid=member"))
        assertEquals(1L, repository().apply { restoreSession() }.thanks(42))
        repo.signIn("Second", "sample-password")
        assertFalse(repo.connectBrowser(owner, "test_u=7; test_sid=member"))
        assertNull(repo.thanks(42))
        repo.continueAsGuest()
        assertNull(repository().apply { restoreSession() }.forumConnected)
    }
}
