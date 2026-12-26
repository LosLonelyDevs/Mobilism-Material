package org.mobilism.material

import org.junit.Assert.*
import org.junit.Test

class ReleaseLinksTest {
    @Test fun opensTopicAndCommentLinksOnBothMobilismDomains() {
        for (domain in listOf("mobilism.org", "mobilism.me")) {
            for (host in listOf("forum.$domain", domain, "www.$domain")) {
                val url = "https://$host/viewtopic.php?f=429&t=6066414&hilit=tivimate"
                assertEquals(ReleaseLinks.Topic(6066414, 429), ReleaseLinks.topic(url))
                assertEquals(ReleaseLinks.Comment(42, 6066414), ReleaseLinks.comment("$url#p42"))
            }
        }
        assertNull(ReleaseLinks.topic("https://forum.mobilism.me.evil.example/viewtopic.php?t=123"))
    }

    @Test fun retainsTheForumForAnnouncementLinksFromReleaseComments() {
        assertEquals(ReleaseLinks.Topic(6464350, 1),
            ReleaseLinks.topic("https://forum.mobilism.org/viewtopic.php?f=1&t=6464350"))
        assertEquals(ReleaseLinks.Topic(6464350, null),
            ReleaseLinks.topic("https://forum.mobilism.org/viewtopic.php?f=1&f=429&t=6464350"))
    }

    @Test fun acceptsTopicLinksWithExtraForumParametersAndAnchors() {
        assertEquals(123L, ReleaseLinks.topicId("https://forum.mobilism.org/viewtopic.php?f=429&t=123#p456"))
        assertEquals(123L, ReleaseLinks.topicId("http://forum.mobilism.org/viewtopic.php?t=123&start=20"))
        assertEquals(123L, ReleaseLinks.topicId("https://www.mobilism.org/viewtopic.php?t=%31%32%33"))
    }

    @Test fun commentPermalinksRoundTripAndRejectAmbiguousPostIds() {
        val ref = ReleaseLinks.Comment(12747480, 6448504)
        assertEquals(ref, ReleaseLinks.comment(ref.url))
        assertEquals(ref, ReleaseLinks.comment("https://forum.mobilism.org/viewtopic.php?t=6448504#p12747480"))
        assertEquals(ReleaseLinks.Comment(42), ReleaseLinks.comment("https://forum.mobilism.org/viewtopic.php?p=42#p42"))
        listOf("p=0", "t=1&p=2&p=3", "t=1&p=2#p3", "t=1&t=2&p=3").forEach {
            assertNull(ReleaseLinks.comment("https://forum.mobilism.org/viewtopic.php?$it"))
        }
        assertNull(ReleaseLinks.comment("https://example.org/viewtopic.php?p=42"))
    }

    @Test fun rejectsOtherHostsAndInvalidOrAmbiguousTopics() {
        listOf(null, "https://forum.mobilism.org.evil.example/viewtopic.php?t=123",
            "https://forum.mobilism.org@evil.example/viewtopic.php?t=123",
            "https://evil.example@forum.mobilism.org/viewtopic.php?t=123",
            "javascript://forum.mobilism.org/viewtopic.php?t=123",
            "https://forum.mobilism.org/viewforum.php?t=123",
            "https://forum.mobilism.org/viewtopic.php?t=-1",
            "https://forum.mobilism.org/viewtopic.php?t=0",
            "https://forum.mobilism.org/viewtopic.php?t=99999999999999999999",
            "https://forum.mobilism.org/viewtopic.php?t=1&t=2",
            "https://forum.mobilism.org/viewtopic.php?p=123"
        ).forEach { assertNull(it, ReleaseLinks.topicId(it)) }
    }
}
