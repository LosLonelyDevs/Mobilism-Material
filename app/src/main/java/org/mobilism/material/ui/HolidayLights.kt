package org.mobilism.material.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import org.mobilism.material.designsystem.LocalReducedMotion

@Composable
internal fun HolidayLights(modifier: Modifier, background: Color, tabCount: Int? = null) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val pulse = if (!LocalReducedMotion.current && lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
        rememberInfiniteTransition(label = "lights").animateFloat(
            initialValue = 0f, targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(6400, easing = LinearEasing)), label = "glow")
    } else null
    val accent = MaterialTheme.colorScheme.primary
    val wire = MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier.graphicsLayer {}.drawWithCache {
        val dark = background.luminance() < 0.45f
        if (size.isEmpty()) return@drawWithCache onDrawBehind {}
        // Scale the strand to its slot. On the tab bar each loop hangs from the tab edges.
        val dp = size.height / 32f
        val arcs = tabCount ?: (size.width / (185 * dp)).roundToInt().coerceIn(1, 10)
        val span = size.width / arcs
        val cord = Path().apply {
            moveTo(0f, 0f)
            repeat(arcs) { i ->
                quadraticTo((i + 0.5f) * span, 22 * dp, (i + 1) * span, 0f)
            }
        }
        val gold = Color(0xFFFFBC53)
        val palette = listOf(gold, Color(0xFFFF6279), Color(0xFF35D4AC), gold, Color(0xFF78ABFF))
        val glowRadius = 19 * dp
        val glow = palette.map { hue ->
            val tone = lerp(hue, accent, 0.08f)
            Brush.radialGradient(0f to tone, 0.38f to tone.copy(alpha = 0.38f),
                1f to tone.copy(alpha = 0f), center = Offset.Zero, radius = glowRadius)
        }
        val bulbs = palette.map { hue ->
            Brush.radialGradient(0f to Color.White, 0.38f to lerp(hue, Color.White, 0.52f),
                0.78f to hue, 1f to lerp(hue, Color.Black, if (dark) 0.08f else 0.24f),
                center = Offset(-dp, -1.3f * dp), radius = 6.3f * dp)
        }
        val perArc = (span / (34 * dp)).roundToInt().coerceIn(3, 9)
        val socket = lerp(wire, background, 0.28f)
        onDrawBehind {
            drawPath(cord, wire.copy(alpha = if (dark) 0.52f else 0.68f), style = Stroke(1.2f * dp))
            for (i in 0 until arcs * perArc) {
                val t = (i % perArc + 0.5f) / perArc
                val x = (i / perArc + t) * span
                val y = 44 * dp * t * (1 - t)
                val index = i % palette.size
                val strength = pulse?.let { 0.76f + 0.24f * sin(it.value + i * 1.87f) } ?: 0.85f
                translate(x, y) {
                    rotate((0.5f - t) * 27f, Offset.Zero) {
                        translate(0f, 9 * dp) {
                            drawCircle(glow[index], glowRadius, Offset.Zero, alpha = strength * if (dark) 0.85f else 0.64f)
                            drawRoundRect(socket, Offset(-2.5f * dp, -9.5f * dp), Size(5 * dp, 5.8f * dp), CornerRadius(dp))
                            drawLine(gold.copy(alpha = 0.75f), Offset(-2.5f * dp, -5 * dp), Offset(2.5f * dp, -5 * dp), dp)
                            drawRoundRect(bulbs[index], Offset(-3.8f * dp, -4.4f * dp), Size(7.6f * dp, 10.5f * dp),
                                CornerRadius(3.8f * dp), alpha = 0.76f + 0.24f * strength)
                            drawCircle(Color.White.copy(alpha = 0.9f), dp, Offset(-1.3f * dp, -1.5f * dp))
                        }
                    }
                }
            }
        }
    })
}
