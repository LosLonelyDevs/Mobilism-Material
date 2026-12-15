package org.mobilism.material.data

import org.junit.Assert.*
import org.junit.Test

class ReleaseThanksTest {
    private val page = """
        <div class="page-category-topic"><h3><a href="./viewtopic.php?t=6489808">App</a></h3></div>
        <div id="p12822925"><article><div class="postbody">
        <div class="content">Thanks! <span id="thanks_describe">and 50 others</span></div>
        <small><span id="thanks_creators_list">
        <a id="thanks_creator_link">A</a><a id="thanks_creator_link">B</a><a id="thanks_creator_link">C</a>
        </span><span id="thanks_describe">and 33 others thanked Author for this post.</span>
        <a id="thanks_creators_show_button">Show more</a></small>
        </div></article></div>
    """

    @Test fun countsTheNamedMembersAndOnlyTheRemainingMembers() {
        assertEquals(36L, ReleaseThanks.count(page, 6489808))
        assertEquals(1004L, ReleaseThanks.count(page.replace("33 others", "1,001 others"), 6489808))
        assertEquals(4L, ReleaseThanks.count(page.replace("33 others", "1 other"), 6489808))
        assertEquals(3L, ReleaseThanks.count(page.substringBefore("and 33"), 6489808))
    }

    @Test fun missingOrMismatchedCountsAreNotZero() {
        val guest = page.substringBefore("<small>")
        assertNull(ReleaseThanks.count(guest, 6489808))
        assertNull(ReleaseThanks.count(page, 1))
        assertNull(ReleaseThanks.count(page.replace("33 others", "many others"), 6489808))
        assertEquals(0L, ReleaseThanks.count(guest + "<a href='?thanks=12822925'>Thank You</a>", 6489808))
    }
}
