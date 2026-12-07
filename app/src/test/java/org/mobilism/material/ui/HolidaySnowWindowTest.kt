package org.mobilism.material.ui

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HolidaySnowWindowTest {
    private fun available(instant: String, zone: String = "America/New_York") =
        isHolidaySnowAvailable(Clock.fixed(Instant.parse(instant), ZoneId.of(zone)))

    @Test fun startsAtLocalMidnightOnChristmasEve() {
        assertFalse(available("2026-12-24T04:59:59.999999999Z"))
        assertTrue(available("2026-12-24T05:00:00Z"))
    }

    @Test fun runsThroughTheLastMomentOfNewYearsDay() {
        assertTrue(available("2027-01-02T04:59:59.999999999Z"))
        assertFalse(available("2027-01-02T05:00:00Z"))
    }

    @Test fun changingTheDeviceZoneCanCrossEitherBoundaryAtTheSameInstant() {
        assertTrue(available("2026-12-23T12:00:00Z", "Pacific/Kiritimati"))
        assertFalse(available("2026-12-23T12:00:00Z", "Pacific/Honolulu"))
        assertFalse(available("2027-01-01T12:00:00Z", "Pacific/Kiritimati"))
        assertTrue(available("2027-01-01T12:00:00Z", "Pacific/Honolulu"))
    }

    @Test fun holidayWindowDoesNotRepeatInOtherYears() {
        assertFalse(available("2026-01-01T12:00:00Z"))
        assertFalse(available("2027-12-24T12:00:00Z"))
        assertFalse(available("2028-01-01T12:00:00Z"))
    }
}
