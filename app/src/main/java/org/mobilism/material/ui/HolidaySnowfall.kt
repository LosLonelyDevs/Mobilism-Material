package org.mobilism.material.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.mobilism.material.designsystem.LocalReducedMotion
import org.mobilism.material.settings.SnowSettings

internal val LocalHolidaySnowAvailable = staticCompositionLocalOf { false }
private class LightPlacement(val background: Color) {
    var tabRows by mutableIntStateOf(0)
}

private val LocalLightPlacement = staticCompositionLocalOf<LightPlacement?> { null }

@Composable
internal fun hasHolidayLights() = LocalLightPlacement.current != null

@Composable
internal fun BrowseHolidayLights(tabCount: Int) {
    val placement = LocalLightPlacement.current ?: return
    // Keep the top strand hidden until the outgoing tab row finishes its navigation transition.
    DisposableEffect(placement) {
        placement.tabRows++
        onDispose { placement.tabRows-- }
    }
    HolidayLights(Modifier.fillMaxWidth().height(24.dp).testTag("browse-lights"), placement.background, tabCount)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun HolidaySnowHost(available: Boolean, enabled: Boolean, snow: SnowSettings = SnowSettings(),
    content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val showSnow = available && enabled && !LocalReducedMotion.current
    val lights = remember(available, snow.lights, colors.background) {
        if (available && snow.lights) LightPlacement(colors.background) else null
    }
    val showLights = lights?.tabRows == 0
    // Scaffolds paint the background role. Let the snow show through that role only.
    val screenColors = remember(colors, showSnow) {
        if (showSnow) colors.copy(background = Color.Transparent) else colors
    }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        if (showSnow) HolidaySnowfall(
            if (colors.background.luminance() < 0.45f) Color.White else Color(0xFF6486A3),
            Modifier.matchParentSize(), snow,
        )
        CompositionLocalProvider(
            LocalHolidaySnowAvailable provides available,
            LocalLightPlacement provides lights,
        ) {
            MaterialTheme(colorScheme = screenColors, motionScheme = MaterialTheme.motionScheme, content = content)
        }
        // Match the single-row toolbar without changing the screen's insets during navigation.
        if (showLights) {
            HolidayLights(Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .padding(top = TopAppBarDefaults.TopAppBarExpandedHeight)
                .fillMaxWidth().height(24.dp).testTag("top-lights"), colors.background)
        }
    }
}

private data class Flake(val x: Float, val y: Float, val radius: Float, val falls: Int, val alpha: Float)

@Composable
private fun HolidaySnowfall(color: Color, modifier: Modifier, snow: SnowSettings) {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!lifecycleState.isAtLeast(Lifecycle.State.STARTED)) return
    val flakes = remember {
        val random = Random(2026)
        List(48 * SnowSettings.volumeRange.last / 100) {
            Flake(random.nextFloat(), random.nextFloat(), 0.9f + random.nextFloat() * 1.4f,
                random.nextInt(1, 4), 0.14f + random.nextFloat() * 0.15f)
        }
    }
    val progress by rememberInfiniteTransition(label = "snowfall").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 80_000, easing = LinearEasing)),
        label = "fall",
    )
    Canvas(modifier.graphicsLayer { }) {
        val base = (size.width.toDp().value * size.height.toDp().value / 14_000f).toInt().coerceIn(1, 48)
        val count = (base * snow.volume / 100).coerceIn(1, flakes.size)
        val phase = progress
        val drift = 8.dp.toPx()
        for (i in 0 until count) {
            val flake = flakes[i]
            val radius = flake.radius.dp.toPx()
            val x = flake.x * size.width + drift * sin((phase + flake.y) * 2.0 * PI).toFloat()
            val y = ((flake.y + phase * flake.falls) % 1f) * (size.height + 2 * radius) - radius
            drawCircle(color, radius, Offset(x, y), alpha = (flake.alpha * snow.opacity / 30f).coerceIn(0f, 1f))
        }
    }
}
