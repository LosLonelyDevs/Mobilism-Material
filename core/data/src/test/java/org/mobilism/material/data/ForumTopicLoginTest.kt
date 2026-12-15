package org.mobilism.material.data

import org.junit.Assert.*
import org.junit.Test

class ForumTopicLoginTest {
    private val form = """
        <form id="login" action="./ucp.php?mode=login&amp;sid=temporary">
          <input type="password" name="password">
          <input name="redirect" value="./viewtopic.php?f=1279&amp;t=6473157&amp;sid=temporary">
        </form>
    """

    @Test fun restrictedTopicReturnsToTheExactDiscussionAfterLogin() {
        val login = requireNotNull(ForumTopicLogin.fromPage(form, 6473157))
        assertEquals("https://forum.mobilism.org/viewtopic.php?f=1279&t=6473157", login.url)
        assertNull(login.read(form))
        val page = """
            <div class="page-category-topic"><h3><a href="./viewtopic.php?f=1279&amp;t=6473157&amp;sid=temporary">Mobilism Material Suggestions</a></h3></div>
            <div id="p12790770" class="row-fluid blue-bar"><article><div class="well well-small mobil-default">
              <div class="postbody"><div class="content">Feature additions</div></div>
            </div></article></div>
        """
        assertNull(login.read(page.replace("6473157", "6473158")))
        val result = (login.read(page) as TopicContent.Forum).discussion
        assertEquals("Mobilism Material Suggestions", result.topic.title)
        assertEquals(login.url, result.topic.browserUrl)
        assertEquals("Feature additions", result.topic.contentHtml)
        assertTrue(result.forumComments!!.items.isEmpty())
    }

    @Test fun ignoresUnrelatedLoginFormsAndForeignRedirects() {
        for (html in listOf(form.replace("./ucp", "https://example.org/ucp"),
            form.replace("./viewtopic", "//example.org/viewtopic"), form.replace("6473157", "6473158"),
            form.replace("6473157", "6473157&amp;t=123"), form.replace("redirect", "other"))) {
            assertNull(ForumTopicLogin.fromPage(html, 6473157))
        }
    }
}
