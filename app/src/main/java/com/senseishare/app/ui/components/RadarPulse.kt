package com.senseishare.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.model.NearbyPeer
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.theme.SenseiFontFamily
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Live interactive monochrome sonar radar plotting real discovered [peers] as tappable blips
 * around the Sensei Share emblem (zero fake/decoy dots).
 */
@Composable
fun SenseiRadarPulse(
    active: Boolean = true,
    peers: List<NearbyPeer> = emptyList(),
    onPeerClick: ((NearbyPeer) -> Unit)? = null,
    onPulseTap: (() -> Unit)? = null,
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

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension * 0.46f

            // Ambient radial dark-gray bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF282830).copy(alpha = if (active) 0.50f else 0.22f),
                        Color(0xFF141418).copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // Static hairline orbital guides + crosshairs
            listOf(0.46f, 0.72f, 0.96f).forEachIndexed { i, frac ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f - i * 0.015f),
                    radius = maxR * frac,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            drawLine(
                color = Color.White.copy(alpha = 0.045f),
                start = Offset(center.x - maxR, center.y),
                end = Offset(center.x + maxR, center.y),
                strokeWidth = 0.8.dp.toPx()
            )
            drawLine(
                color = Color.White.copy(alpha = 0.045f),
                start = Offset(center.x, center.y - maxR),
                end = Offset(center.x, center.y + maxR),
                strokeWidth = 0.8.dp.toPx()
            )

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
            }
        }

        // Center hub (tappable to send an immediate radar burst)
        Box(
            modifier = if (onPulseTap != null) {
                Modifier.senseiBounceClick(scaleDown = 0.92f) { onPulseTap() }
            } else {
                Modifier
            },
            contentAlignment = Alignment.Center
        ) {
            centerContent()
        }

        // Real discovered peer blips plotted cleanly around orbital rings
        if (peers.isNotEmpty()) {
            val minSidePx = constraints.maxWidth.coerceAtMost(constraints.maxHeight).toFloat()
            val maxRadiusPx = minSidePx * 0.46f
            val visiblePeers = peers.take(6)

            visiblePeers.forEachIndexed { idx, peer ->
                val ringFrac = if (idx % 2 == 0) 0.72f else 0.90f
                val baseAngleDeg = -55.0 + idx * (360.0 / visiblePeers.size.coerceAtLeast(1))
                val jitterDeg = ((abs(peer.id.hashCode()) % 18) - 9).toDouble()
                val rad = (baseAngleDeg + jitterDeg) * (PI / 180.0)
                val ox = (cos(rad) * maxRadiusPx * ringFrac).roundToInt()
                val oy = (sin(rad) * maxRadiusPx * ringFrac).roundToInt()

                Column(
                    modifier = Modifier
                        .offset { IntOffset(ox, oy) }
                        .senseiBounceClick(scaleDown = 0.90f) { onPeerClick?.invoke(peer) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(modifier = Modifier.size(38.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(SenseiColors.Titanium)
                                .border(1.5.dp, Color(0xFF0A0A0D), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = peer.name.take(1).uppercase(),
                                fontFamily = SenseiFontFamily,
                                color = SenseiColors.Obsidian,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF0F0F13))
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(SenseiColors.StatusReady)
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xD9101014))
                            .border(0.6.dp, Color(0x28FFFFFF), RoundedCornerShape(50))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = peer.name.take(10),
                            fontFamily = SenseiFontFamily,
                            color = SenseiColors.Titanium,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
