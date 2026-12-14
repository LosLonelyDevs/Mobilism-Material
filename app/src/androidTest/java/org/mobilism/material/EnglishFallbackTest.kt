package org.mobilism.material

import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mobilism.material.test.R as TestR

class EnglishFallbackTest {
    @Test fun missingHungarianStringUsesEnglish() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val config = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("hu"))
        }
        val localized = context.createConfigurationContext(config)
        assertEquals("Nyelv", localized.getString(TestR.string.fallback_control))
        assertEquals("Download help", localized.getString(TestR.string.fallback_english_only))
    }
}
