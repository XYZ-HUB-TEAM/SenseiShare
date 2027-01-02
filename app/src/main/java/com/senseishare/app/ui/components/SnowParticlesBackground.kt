package com.senseishare.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

private class SnowFlake(
    var x: Float,          // normalized 0..1
    var y: Float,          // normalized 0..1
    val depth: Float,      // 0.35 (far) .. 1.0 (near)
    val radiusDp: Float,   // visual size
    val fallSpeed: Float,  // normalized screen heights per sec
    val baseAlpha: Float,
    val swayAmp: Float,    // horizontal gentle sway
    val swayFreq: Float,
    val phase: Float
)

/**
 * Multi-layer ambient white snowfield for Sensei Share's obsidian theme.
 * Reacts smoothly to tab switches with a depth-parallax horizontal wind burst
 * and subtle directional velocity streaks that settle back into calm falling snow.
 */
@Composable
fun SnowParticlesBackground(
    tabIndex: Int,
    modifier: Modifier = Modifier,
    flakeCount: Int = 46
) {
    if (flakeCount <= 0) return
    val flakes = remember(flakeCount) {
        val rng = Random(20270102)
        List(flakeCount) { idx ->
            val depth = when {
                idx < flakeCount * 0.45f -> 0.30f + rng.nextFloat() * 0.25f   // distant dust
                idx < flakeCount * 0.80f -> 0.56f + rng.nextFloat() * 0.24f   // mid layer
                else -> 0.82f + rng.nextFloat() * 0.22f                       // crisp foreground
            }
            SnowFlake(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                depth = depth,
                radiusDp = 0.85f + depth * 1.65f,
                fallSpeed = 0.022f + depth * 0.048f,
                baseAlpha = 0.14f + depth * 0.42f,
                swayAmp = 0.008f + depth * 0.012f,
                swayFreq = 0.55f + rng.nextFloat() * 0.75f,
                phase = rng.nextFloat() * (2f * PI.toFloat())
            )
        }
    }

    // Track previous tab index & physics state without triggering recomposition on every frame
    val physics = remember {
        object {
            var lastTabIndex = tabIndex
            var windVelocityX = 0f   // normalized widths per second (+right, -left)
            var elapsedSec = 0f
        }
    }
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(tabIndex) {
        val delta = tabIndex - physics.lastTabIndex
        if (delta != 0) {
            // Moving to a right-side tab pushes snow leftward (parallax camera motion)
            val direction = if (delta > 0) -1f else 1f
            val magnitude = delta.let { abs(it).coerceIn(1, 3) }
            physics.windVelocityX += direction * (0.95f + 0.32f * (magnitude - 1))
            physics.windVelocityX = physics.windVelocityX.coerceIn(-2.2f, 2.2f)
            physics.lastTabIndex = tabIndex
        }
    }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nowNanos ->
                if (lastNanos == 0L) {
                    lastNanos = nowNanos
                } else {
                    val dt = ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastNanos = nowNanos
                    physics.elapsedSec += dt

                    val wind = physics.windVelocityX
                    // Exponential decay returns wind smoothly back to 0 in ~0.7s
                    physics.windVelocityX *= exp(-4.1f * dt)
                    if (abs(physics.windVelocityX) < 0.004f) {
                        physics.windVelocityX = 0f
                    }

                    val t = physics.elapsedSec
                    for (i in flakes.indices) {
                        val f = flakes[i]
                        f.y += f.fallSpeed * dt
                        val sway = sin((t * f.swayFreq + f.phase).toDouble()).toFloat() * f.swayAmp
                        // Near flakes rush much faster during tab switches for rich parallax depth
                        val parallaxWind = wind * (0.28f + f.depth * f.depth * 0.92f)
                        f.x += (sway + parallaxWind) * dt

                        // Seamless toroidal wrap around screen edges
                        if (f.y > 1.04f) {
                            f.y = -0.04f
                        }
                        while (f.x > 1.06f) f.x -= 1.12f
                        while (f.x < -0.06f) f.x += 1.12f
                    }
                    frameTick = nowNanos
                }
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        // Read frameTick so only Canvas draw phase invalidates (zero Compose layout/recompose overhead!)
        val tick = frameTick
        if (tick < 0L) return@Canvas
        val w = size.width
        val h = size.height
        val wind = physics.windVelocityX
        val windAbs = abs(wind)
        val t = physics.elapsedSec

        for (i in flakes.indices) {
            val f = flakes[i]
            val px = f.x * w
            val py = f.y * h
            val r = f.radiusDp.dp.toPx()

            // Subtle twinkle so snow feels alive against deep obsidian black
            val twinkle = 0.80f + 0.20f * sin((t * 1.4f + f.phase * 1.7f).toDouble()).toFloat()
            // Gentle vignette fade near top/bottom edges
            val edgeFade = when {
                f.y < 0.06f -> (f.y / 0.06f).coerceIn(0f, 1f)
                f.y > 0.94f -> ((1f - f.y) / 0.06f).coerceIn(0f, 1f)
                else -> 1f
            }
            val alpha = (f.baseAlpha * twinkle * edgeFade).coerceIn(0f, 0.72f)
            if (alpha <= 0.01f) continue

            // Crisp soft outer glow halo on foreground flakes
            if (f.depth > 0.78f) {
                drawCircle(
                    color = Color.White.copy(alpha = alpha * 0.22f),
                    radius = r * 2.4f,
                    center = Offset(px, py)
                )
            }

            // Directional velocity streak when tab-switch wind blows strongly
            val streakStrength = windAbs * f.depth
            if (streakStrength > 0.08f) {
                val dx = -wind * f.depth * f.depth * 24.dp.toPx()
                val dy = -f.fallSpeed * 18.dp.toPx() * streakStrength.coerceAtMost(1f)
                drawLine(
                    color = Color.White.copy(alpha = (alpha * 0.72f).coerceIn(0f, 0.55f)),
                    start = Offset(px, py),
                    end = Offset(px + dx, py + dy),
                    strokeWidth = (r * 1.15f).coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )
            }

            drawCircle(
                color = Color.White.copy(alpha = alpha),
                radius = r,
                center = Offset(px, py)
            )
        }
    }
}
