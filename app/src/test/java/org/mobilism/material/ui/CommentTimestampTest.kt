package org.mobilism.material.ui

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class CommentTimestampTest {
    private val zone = ZoneId.of("America/New_York")

    @Test fun countsHoursTodayAndCalendarDaysAfterMidnight() {
        val posted = Instant.parse("2026-11-01T04:30:00Z")
        fun age(at: String) = commentAge(posted, Instant.parse(at), zone)
        assertEquals(CommentAge(15, ChronoUnit.MINUTES, posted.plusSeconds(960)), age("2026-11-01T04:45:00Z"))
        assertEquals(CommentAge(2, ChronoUnit.HOURS, posted.plusSeconds(10800)), age("2026-11-01T06:30:00Z"))
        assertEquals(Instant.parse("2026-11-02T05:00:00Z"), age("2026-11-02T04:45:00Z").nextChange)
        assertEquals(1, age("2026-11-02T05:00:00Z").count)
        assertEquals(ChronoUnit.DAYS, age("2026-11-02T05:00:00Z").unit)
        assertEquals(16, age("2026-11-17T05:00:00Z").count)
    }

    @Test fun justNowAndMinuteBoundariesIncludeMidnight() {
        val posted = Instant.parse("2026-12-12T04:59:50Z")
        fun age(seconds: Long) = commentAge(posted, posted.plusSeconds(seconds), zone)
        assertEquals(CommentAge(0, ChronoUnit.MINUTES, posted.plusSeconds(60)), age(59))
        assertEquals(1, age(60).count)
        assertEquals(59, age(3599).count)
        assertEquals(ChronoUnit.DAYS, age(3600).unit)
        assertEquals(ChronoUnit.HOURS, commentAge(posted, posted.plusSeconds(3600), ZoneId.of("UTC")).unit)
    }
}
