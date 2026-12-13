package org.mobilism.material.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseViewCountTest {
    private fun format(count: Long, locale: Locale = Locale.US) =
        compactViews(count, locale, arrayOf("K", "M", "B"))

    @Test fun abbreviatesOnlyLargeCounts() {
        assertEquals("999", format(999))
        assertEquals("1K", format(1000))
        assertEquals("1.2K", format(1200))
        assertEquals("12.8K", format(12800))
        assertEquals("12,8K", format(12800, Locale.GERMANY))
    }

    @Test fun roundsOnceAndCarriesIntoTheNextUnit() {
        assertEquals("1.3K", format(1250))
        assertEquals("999.9K", format(999949))
        assertEquals("1M", format(999950))
        assertEquals("1.2M", format(1249999))
        assertEquals("2.5B", format(2500000000))
    }
}
