package org.mobilism.material.data

import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ForumSignInTest {
    private val form = """<form id="login" method="post" action="./ucp.php?mode=login&amp;sid=example">
        <input name="password" type="password"><input type="hidden" name="sid" value="example">
        <input type="hidden" name="redirect" value="https://example.org/">
        <input type="checkbox" name="autologin"><button name="login" value="Login"></button></form>"""

    @Test fun sendsOnlyTheForumLoginFieldsOnce() {
        val body = requireNotNull(ForumSignIn.body(form, "Reader", "test"))
        assertTrue(body.isOneShot())
        val fields = Buffer().also(body::writeTo).readUtf8()
        assertTrue(fields.contains("sid=example"))
        assertTrue(fields.contains("autologin=on"))
        assertFalse(fields.contains("example.org"))
    }

    @Test fun skipsForeignActionsAndChallengePages() {
        for (page in listOf("<html>challenge</html>", form.replace("./ucp", "https://example.org/ucp"),
            form.replace("mode=login", "mode=register"), form.replace("post", "get"))) {
            assertNull(ForumSignIn.body(page, "Reader", "test"))
        }
    }
}
