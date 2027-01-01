package com.senseishare.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferProgress
import com.senseishare.app.model.TransferStatus
import com.senseishare.app.theme.SenseiColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen obsidian transfer HUD with glowing circular progress ring,
 * real-time speed area sparkline, orbiting comet indicator, and completion burst.
 */
@Composable
fun TransferProgressOverlay(
    progress: TransferProgress?,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onOpenWifiSettings: () -> Unit = {}
) {
    val haptics = LocalHapticFeedback.current

    AnimatedVisibility(
        visible = progress != null,
        enter = fadeIn(tween(240)) + scaleIn(initialScale = 0.94f, animationSpec = spring(dampingRatio = 0.82f)),
        exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.96f)
    ) {
        val state = progress ?: return@AnimatedVisibility
        val animatedFraction by animateFloatAsState(
            targetValue = state.fraction,
            animationSpec = tween(durationMillis = 220, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            label = "ringFraction"
        )
        val orbitAngleState = rememberContinuousAngleState(durationMillis = 2200)
        val doneBurst = remember { Animatable(0f) }

        LaunchedEffect(state.status) {
            if (state.status == TransferStatus.COMPLETED) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                doneBurst.snapTo(0f)
                doneBurst.animateTo(1f, tween(durationMillis = 700, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SenseiColors.Obsidian.copy(alpha = 0.94f))
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(30.dp))
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SenseiColors.Graphite)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    val isWormhole = state.mode == com.senseishare.app.model.ShareMode.WORMHOLE
                    val label = when {
                        state.status == TransferStatus.CONNECTING && isWormhole -> "WORMHOLE  •  ${state.peerName.uppercase()}"
                        state.status == TransferStatus.CONNECTING -> "CONNECTING TO ${state.peerName.uppercase()}"
                        state.status == TransferStatus.COMPLETED && isWormhole -> "WORMHOLE TRANSFER COMPLETE"
                        state.status == TransferStatus.COMPLETED -> "TRANSFER COMPLETE"
                        state.status == TransferStatus.FAILED && isWormhole -> "WORMHOLE FAILED"
                        state.status == TransferStatus.FAILED -> "CONNECTION / TRANSFER FAILED"
                        state.status == TransferStatus.CANCELLED -> "TRANSFER CANCELLED"
                        state.direction == TransferDirection.SENT && isWormhole -> "WORMHOLE  •  SENDING P2P"
                        isWormhole -> "WORMHOLE  •  RECEIVING P2P"
                        state.direction == TransferDirection.SENT -> "SENDING TO ${state.peerName.uppercase()}"
                        else -> "RECEIVING FROM ${state.peerName.uppercase()}"
                    }
                    Text(
                        text = label,
                        color = when (state.status) {
                            TransferStatus.COMPLETED -> SenseiColors.StatusReady
                            TransferStatus.FAILED -> SenseiColors.StatusError
                            else -> SenseiColors.Silver
                        },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(26.dp))

                // Glowing Progress Ring + Checkmark Burst
                Box(
                    modifier = Modifier.size(204.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeW = 10.dp.toPx()
                        val ringPad = 18.dp.toPx()
                        val radius = (size.minDimension - ringPad * 2f) / 2f
                        val arcTopLeft = Offset(center.x - radius, center.y - radius)
                        val arcSize = Size(radius * 2f, radius * 2f)

                        // Completion shockwave ring
                        if (state.status == TransferStatus.COMPLETED && doneBurst.value > 0f) {
                            val b = doneBurst.value
                            drawCircle(
                                color = SenseiColors.StatusReady.copy(alpha = (1f - b) * 0.45f),
                                radius = radius + b * 24.dp.toPx(),
                                center = center,
                                style = Stroke(width = (3f * (1f - b)).dp.toPx())
                            )
                        }

                        // Background dark-gray track
                        drawArc(
                            color = SenseiColors.Charcoal,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )

                        // Soft outer bloom glow stroke
                        val sweep = 360f * animatedFraction
                        val activeColor = when (state.status) {
                            TransferStatus.COMPLETED -> SenseiColors.StatusReady
                            TransferStatus.FAILED -> SenseiColors.StatusError
                            else -> SenseiColors.Titanium
                        }
                        if (sweep > 1f) {
                            drawArc(
                                color = activeColor.copy(alpha = 0.16f),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW * 2.2f, cap = StrokeCap.Round)
                            )
                            drawArc(
                                brush = Brush.sweepGradient(
                                    0f to SenseiColors.Ash,
                                    0.5f to activeColor,
                                    1f to SenseiColors.Titanium
                                ),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }

                        // Orbiting comet dot when connecting or active
                        if (state.status == TransferStatus.ACTIVE || state.status == TransferStatus.CONNECTING) {
                            val rad = Math.toRadians((orbitAngleState.value - 90f).toDouble())
                            val cometR = radius + strokeW * 1.45f
                            val cx = center.x + (cos(rad) * cometR).toFloat()
                            val cy = center.y + (sin(rad) * cometR).toFloat()
                            drawCircle(
                                color = Color.White.copy(alpha = 0.25f),
                                radius = 5.dp.toPx(),
                                center = Offset(cx, cy)
                            )
                            drawCircle(
                                color = SenseiColors.Titanium,
                                radius = 2.dp.toPx(),
                                center = Offset(cx, cy)
                            )
                        }

                        // Animated checkmark on completion
                        if (state.status == TransferStatus.COMPLETED) {
                            val p = doneBurst.value.coerceIn(0f, 1f)
                            val check = Path().apply {
                                val start = Offset(center.x - 24.dp.toPx(), center.y + 2.dp.toPx())
                                val mid = Offset(center.x - 6.dp.toPx(), center.y + 18.dp.toPx())
                                val end = Offset(center.x + 26.dp.toPx(), center.y - 16.dp.toPx())
                                moveTo(start.x, start.y)
                                val p1 = (p * 2f).coerceIn(0f, 1f)
                                lineTo(
                                    start.x + (mid.x - start.x) * p1,
                                    start.y + (mid.y - start.y) * p1
                                )
                                if (p > 0.5f) {
                                    val p2 = ((p - 0.5f) * 2f).coerceIn(0f, 1f)
                                    lineTo(
                                        mid.x + (end.x - mid.x) * p2,
                                        mid.y + (end.y - mid.y) * p2
                                    )
                                }
                            }
                            drawPath(
                                path = check,
                                color = SenseiColors.StatusReady,
                                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                    }

                    if (state.status != TransferStatus.COMPLETED) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = when (state.status) {
                                    TransferStatus.CONNECTING -> "•••"
                                    TransferStatus.FAILED -> "!"
                                    else -> "${(animatedFraction * 100).toInt()}%"
                                },
                                color = if (state.status == TransferStatus.FAILED) SenseiColors.StatusError else SenseiColors.Titanium,
                                fontSize = if (state.status == TransferStatus.CONNECTING) 28.sp else 36.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = when (state.status) {
                                    TransferStatus.ACTIVE -> FormatUtils.formatSpeed(state.speedBytesPerSec)
                                    TransferStatus.CONNECTING -> "WAIT"
                                    else -> state.status.name
                                },
                                color = SenseiColors.Ash,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = state.currentFileName,
                    color = SenseiColors.Titanium,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                if (state.status == TransferStatus.FAILED && !state.errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.errorMessage,
                        color = SenseiColors.Ash,
                        fontSize = 12.5.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                } else if (state.status != TransferStatus.CONNECTING) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append("File ${state.currentFileIndex}/${state.totalFiles}")
                            append("  •  ")
                            append(FormatUtils.formatBytes(state.transferredBytes))
                            append(" / ")
                            append(FormatUtils.formatBytes(state.totalBytes))
                            if (state.status == TransferStatus.ACTIVE && state.etaSeconds > 0L) {
                                append("  •  ${FormatUtils.formatEta(state.etaSeconds)}")
                            }
                        },
                        color = SenseiColors.Pewter,
                        fontSize = 12.sp
                    )
                }
                val note = state.statusNote ?: if (state.status == TransferStatus.COMPLETED && state.verified) "CRC32 integrity verified" else null
                if (!note.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = note,
                        color = if (state.verified && state.status == TransferStatus.COMPLETED) {
                            SenseiColors.StatusReady
                        } else {
                            SenseiColors.Silver
                        },
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.6.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }

                // Live transfer speed area sparkline
                if (state.speedHistoryMbps.size >= 2) {
                    Spacer(modifier = Modifier.height(18.dp))
                    SpeedSparkline(
                        samples = state.speedHistoryMbps,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                if (state.status == TransferStatus.FAILED && state.showWifiSettingsAction) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(16.dp))
                            .senseiBounceClick { onOpenWifiSettings() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "OPEN WI-FI SETTINGS",
                            color = SenseiColors.Titanium,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                val isDone = state.status != TransferStatus.ACTIVE && state.status != TransferStatus.CONNECTING
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (isDone) SenseiColors.Titanium else SenseiColors.Charcoal)
                        .border(
                            1.dp,
                            if (isDone) Color.Transparent else SenseiColors.HairlineBright,
                            RoundedCornerShape(18.dp)
                        )
                        .senseiBounceClick {
                            if (isDone) onDismiss() else onCancel()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            isDone -> "DONE"
                            state.status == TransferStatus.CONNECTING -> "CANCEL"
                            else -> "CANCEL TRANSFER"
                        },
                        color = if (isDone) SenseiColors.Obsidian else SenseiColors.Titanium,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedSparkline(
    samples: List<Float>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (samples.size < 2) return@Canvas
        val maxVal = (samples.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val areaPath = Path()
        samples.forEachIndexed { idx, value ->
            val x = idx * stepX
            val y = size.height - (value / maxVal).coerceIn(0f, 1f) * (size.height * 0.85f) - 2f
            if (idx == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, size.height)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(size.width, size.height)
        areaPath.close()

        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.20f),
                    Color.Transparent
                )
            )
        )
        drawPath(
            path = linePath,
            color = SenseiColors.Silver,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
