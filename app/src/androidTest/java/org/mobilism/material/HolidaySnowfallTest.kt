package org.mobilism.material

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mobilism.material.designsystem.LocalReducedMotion
import org.mobilism.material.designsystem.MobilismTheme
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.ui.AccessibilityScreen
import org.mobilism.material.settings.SnowSettings
import org.mobilism.material.ui.BrowseHolidayLights
import org.mobilism.material.ui.HolidaySnowHost
import org.mobilism.material.ui.SettingsScreen
import org.mobilism.material.data.DebridRepository
import org.mobilism.material.data.DebridState
import org.mobilism.material.ui.isHolidaySnowAvailable
import org.mobilism.material.ui.rememberHolidaySnowAvailable
import org.mobilism.material.data.FeatureGate
import org.mobilism.material.data.RemoteAppConfig
import org.mobilism.material.remote.FeatureGateCache

@RunWith(AndroidJUnit4::class)
class HolidaySnowfallTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun savedPreviewShowsTheSettingOutsideTheScheduleOnlyForItsAccount() {
        val prefs = compose.activity.getSharedPreferences("test-preview-gate", 0)
        prefs.edit().clear().commit()
        fun cache() = FeatureGateCache({ prefs.getString(it, null) }, { k, v -> prefs.edit().putString(k, v).apply() })
        try {
            val first = cache()
            val gate = FeatureGate.SnowBackground
            first.accountChanged("LocalTester", true)
            val result = RemoteAppConfig.parse("""{"schema":2,"gateValues":{"${gate.wireKey}":true}}""", true)
            first.accept(checkNotNull(first.beginIfDue()), checkNotNull(result.gateValues))
            val restored = cache()
            restored.accountChanged("localtester", true)
            val store = AppearanceStore(compose.activity)
            compose.setContent {
                val flags by restored.values.collectAsState()
                val appearance by store.state.collectAsState()
                MobilismTheme(reduceMotion = true) {
                    HolidaySnowHost(rememberHolidaySnowAvailable(flags[gate]), enabled = true) {
                        AccessibilityScreen(appearance, store) {}
                    }
                }
            }
            val label = compose.activity.getString(R.string.appearance_holiday_snow)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription(label))
            compose.onNodeWithContentDescription(label).assertIsDisplayed()
            compose.runOnIdle { restored.accountChanged("AnotherUser", true) }
            if (isHolidaySnowAvailable()) compose.onNodeWithContentDescription(label).assertExists()
            else compose.onNodeWithContentDescription(label).assertDoesNotExist()
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun switchOnlyAppearsDuringTheHolidayAndRemembersOptOut() {
        val context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("snow-test-$name", mode)
        }
        val prefs = context.getSharedPreferences("material-appearance", 0)
        prefs.edit().clear().commit()
        try {
            val store = AppearanceStore(context)
            val available = mutableStateOf(false)
            val label = compose.activity.getString(R.string.appearance_holiday_snow)
            compose.setContent {
                val state by store.state.collectAsState()
                MobilismTheme(reduceMotion = true) {
                    HolidaySnowHost(available.value, state.holidaySnow) {
                        AccessibilityScreen(state, store) {}
                    }
                }
            }
            val list = compose.onNode(hasScrollToIndexAction())
            val reduceMotion = compose.activity.getString(R.string.appearance_reduce_motion)
            list.performScrollToNode(hasContentDescription(reduceMotion))
            compose.onNodeWithContentDescription(label).assertDoesNotExist()
            compose.runOnIdle { available.value = true }
            list.performScrollToNode(hasContentDescription(label))
            val layout = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            assertEquals(1, layout.single().lineCount)
            compose.onNodeWithContentDescription(label).assertIsDisplayed().assertIsOn().performClick().assertIsOff()
            val restored = AppearanceStore(context)
            assertFalse(restored.state.value.holidaySnow)
            runBlocking { restored.load() }
            assertFalse(restored.state.value.holidaySnow)
            compose.runOnIdle { available.value = false }
            compose.onNodeWithContentDescription(label).assertDoesNotExist()
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun holidayControlsShareAvailabilityAndKeepTheirValues() {
        val context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("holiday-controls-$name", mode)
        }
        val prefs = context.getSharedPreferences("material-appearance", 0)
        prefs.edit().clear().commit()
        try {
            val store = AppearanceStore(context)
            val available = mutableStateOf(true)
            val lights = context.getString(R.string.holiday_lights)
            val opacity = context.getString(R.string.snow_opacity)
            val volume = context.getString(R.string.snow_volume)
            compose.setContent {
                val state by store.state.collectAsState()
                MobilismTheme {
                    HolidaySnowHost(available.value, state.holidaySnow, state.snow) {
                        AccessibilityScreen(state, store) {}
                    }
                }
            }
            val list = compose.onNode(hasScrollToIndexAction())
            fun adjust(label: String, value: Float) {
                list.performScrollToNode(hasContentDescription(label))
                compose.onNodeWithContentDescription(label).performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
            }
            assertEquals(75, store.state.value.snow.opacity)
            assertEquals(150, store.state.value.snow.volume)
            assertEquals(100, store.state.value.snow.volumePercent)
            list.performScrollToNode(hasContentDescription(volume))
            compose.onNodeWithContentDescription(volume).assert(
                SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription,
                    context.getString(R.string.snow_percent, 100)))
            adjust(opacity, 60f)
            adjust(volume, 225f)
            list.performScrollToNode(hasContentDescription(lights))
            compose.onNodeWithContentDescription(lights).assertIsOn().performClick().assertIsOff()
            val restored = AppearanceStore(context).state.value.snow
            assertFalse(restored.lights)
            assertEquals(60, restored.opacity)
            assertEquals(225, restored.volume)
            assertEquals(150, restored.volumePercent)
            compose.runOnIdle { available.value = false }
            listOf(opacity, volume, lights).forEach { compose.onNodeWithContentDescription(it).assertDoesNotExist() }
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun returningLightsKeepSettingsHeadingAndContentInPlace() {
        val available = mutableStateOf(false)
        val outgoingTabs = mutableStateOf(true)
        val repository = DebridRepository(compose.activity)
        compose.setContent {
            MobilismTheme {
                HolidaySnowHost(available.value, enabled = false) {
                    SettingsScreen(DebridState(), repository, {}, {}, {})
                    if (outgoingTabs.value) BrowseHolidayLights(3)
                }
            }
        }
        val heading = compose.onNodeWithText(compose.activity.getString(R.string.settings_title))
        val appearance = compose.onNodeWithText(compose.activity.getString(R.string.appearance_title))
        fun positions() = heading.getUnclippedBoundsInRoot() to appearance.getUnclippedBoundsInRoot()
        val initial = positions()
        available.value = true
        compose.onNodeWithTag("browse-lights").assertIsDisplayed()
        assertEquals(initial, positions())
        outgoingTabs.value = false
        compose.onNodeWithTag("top-lights").assertIsDisplayed()
        assertEquals(initial, positions())
        compose.mainClock.advanceTimeBy(1200)
        assertEquals(initial, positions())
        available.value = false
        assertEquals(initial, positions())
    }

    @Test fun lightsSweepInThenPulseUnlessMotionIsReduced() {
        val reduced = mutableStateOf(false)
        val tabs = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MobilismTheme {
                CompositionLocalProvider(LocalReducedMotion provides reduced.value) {
                    HolidaySnowHost(true, enabled = false) {
                        if (tabs.value) BrowseHolidayLights(3)
                    }
                }
            }
        }
        fun frame() = compose.onNodeWithTag("top-lights").captureToImage().asAndroidBitmap()
        tabs.value = false
        compose.mainClock.advanceTimeBy(500)
        val wave = frame()
        compose.mainClock.advanceTimeBy(750)
        val lit = frame()
        assertFalse(wave.sameAs(lit))
        // Sample the next beat after the held third note.
        compose.mainClock.advanceTimeBy(750)
        assertFalse(lit.sameAs(frame()))
        reduced.value = true
        compose.mainClock.advanceTimeBy(100)
        val steady = frame()
        compose.mainClock.advanceTimeBy(1500)
        assertTrue(steady.sameAs(frame()))
    }

    @Test fun tabLightsReplaceTheTopStrandUntilTabsLeave() {
        val tabs = mutableStateOf(false)
        val available = mutableStateOf(true)
        compose.setContent {
            MobilismTheme {
                HolidaySnowHost(available.value, enabled = false) {
                    if (tabs.value) BrowseHolidayLights(3)
                }
            }
        }
        val top = compose.onNodeWithTag("top-lights")
        val browse = compose.onNodeWithTag("browse-lights")
        top.assertIsDisplayed()
        browse.assertDoesNotExist()
        tabs.value = true
        browse.assertIsDisplayed()
        top.assertDoesNotExist()
        available.value = false
        browse.assertDoesNotExist()
        top.assertDoesNotExist()
        available.value = true
        browse.assertIsDisplayed()
        top.assertDoesNotExist()
        tabs.value = false
        top.assertIsDisplayed()
        browse.assertDoesNotExist()
    }

    @Test fun snowMovesBehindThePageAndStopsForReducedMotionOrOptOut() {
        val available = mutableStateOf(false)
        val enabled = mutableStateOf(true)
        val reduced = mutableStateOf(false)
        var taps = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MobilismTheme {
                CompositionLocalProvider(LocalReducedMotion provides reduced.value) {
                    Box(Modifier.size(260.dp, 340.dp).testTag("page")) {
                        HolidaySnowHost(available.value, enabled.value, SnowSettings(lights = false)) {
                            Scaffold { padding ->
                                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(72.dp).background(Color.Blue).clickable { taps++ }.testTag("control"))
                                }
                            }
                        }
                    }
                }
            }
        }
        fun frame() = compose.onNodeWithTag("page").captureToImage().asAndroidBitmap()
        fun advance() = compose.mainClock.advanceTimeBy(100)

        advance()
        val plain = frame()
        val control = compose.onNodeWithTag("control")
        val plainControl = control.captureToImage().asAndroidBitmap()
        available.value = true
        advance()
        val first = frame()
        assertFalse("Snow should be visible behind the scaffold", plain.sameAs(first))
        compose.mainClock.advanceTimeBy(2_000)
        assertFalse("Flakes should change position", first.sameAs(frame()))
        assertTrue("The foreground must keep its original pixels", plainControl.sameAs(control.captureToImage().asAndroidBitmap()))
        reduced.value = true
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("Reduced motion removes snowfall", plain.sameAs(frame()))
        reduced.value = false
        enabled.value = false
        advance()
        assertTrue("Opting out removes snowfall", plain.sameAs(frame()))
        enabled.value = true
        advance()
        control.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, taps) }
    }
}
