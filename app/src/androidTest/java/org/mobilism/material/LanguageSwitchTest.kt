package org.mobilism.material

import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.mobilism.material.data.DebridRepository
import org.mobilism.material.data.DebridState
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.ui.SettingsScreen

class LanguageSwitchTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun switchingLanguageKeepsSettingsAndWindowAlive() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(instrumentation.targetContext.applicationContext is MobilismApplication)
        val previous = AppCompatDelegate.getApplicationLocales()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var original: MainActivity
                scenario.onActivity { activity ->
                    original = activity
                    activity.setContent {
                        val repository = remember { DebridRepository(activity) }
                        MobilismTheme { SettingsScreen(DebridState(), repository, {}, {}, {}) }
                    }
                }
                val window = original.window.decorView
                fun select(name: String, title: String) {
                    compose.onNodeWithText(original.getString(R.string.settings_language)).performClick()
                    compose.onNode(hasText(name) and hasAnyAncestor(isPopup())).performClick()
                    compose.waitUntil(10_000) {
                        compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
                    }
                    compose.onAllNodesWithText(title).onFirst().assertIsDisplayed()
                    compose.onNodeWithText(name).assertIsDisplayed()
                    scenario.onActivity {
                        assertSame(original, it)
                        assertSame(window, it.window.decorView)
                    }
                }
                select("Magyar", "Beállítások")
                select("English", "Settings")
            }
        } finally {
            instrumentation.runOnMainSync { AppCompatDelegate.setApplicationLocales(previous) }
        }
    }
}
