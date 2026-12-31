package com.senseishare.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.senseishare.app.theme.SenseiColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Monochrome sonar radar pulse + faint sweep beam around the Sensei Share emblem.
 */
@Composable
fun SenseiRadarPulse(
    active: Boolean = true,
    modifier: Modifier = Modifier,
    centerContent: @Composable () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val wave1State = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave1"
    )
    val sweepAngleState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepAngle"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension * 0.49f

            // Ambient radial dark-gray bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF282830).copy(alpha = if (active) 0.50f else 0.25f),
                        Color(0xFF141418).copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // Static hairline orbital guides
            listOf(0.46f, 0.72f, 0.96f).forEachIndexed { i, frac ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.06f - i * 0.012f),
                    radius = maxR * frac,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            if (active) {
                val sweepAngle = sweepAngleState.value
                val wave1 = wave1State.value
                // Rotating radar sweep wedge
                rotate(degrees = sweepAngle, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to Color.Transparent,
                            0.74f to Color.Transparent,
                            0.94f to Color.White.copy(alpha = 0.065f),
                            1.0f to Color.White.copy(alpha = 0.14f),
                            center = center
                        ),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = true,
                        topLeft = Offset(center.x - maxR, center.y - maxR),
                        size = androidx.compose.ui.geometry.Size(maxR * 2f, maxR * 2f)
                    )
                }

                // 3 staggered expanding sonar waves
                listOf(0f, 0.33f, 0.66f).forEach { phase ->
                    val p = (wave1 + phase) % 1f
                    val r = maxR * (0.28f + 0.70f * p)
                    val fade = (1f - p) * (1f - p)
                    drawCircle(
                        color = SenseiColors.Titanium.copy(alpha = fade * 0.34f),
                        radius = r,
                        center = center,
                        style = Stroke(width = (1.8f - 0.9f * p).dp.toPx())
                    )
                }

                // Tiny orbiting silver telemetry beacon dot
                val rad = Math.toRadians(sweepAngle.toDouble())
                val dotR = maxR * 0.72f
                val dotCenter = Offset(
                    center.x + (cos(rad) * dotR).toFloat(),
                    center.y + (sin(rad) * dotR).toFloat()
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.22f),
                    radius = 6.dp.toPx(),
                    center = dotCenter
                )
                drawCircle(
                    color = SenseiColors.Titanium,
                    radius = 2.2.dp.toPx(),
                    center = dotCenter
                )
            }
        }

        centerContent()
    }
}
