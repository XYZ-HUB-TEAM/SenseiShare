package com.senseishare.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.network.UpdateReleaseInfo
import com.senseishare.app.theme.SenseiColors
import kotlin.math.cos
import kotlin.math.sin

sealed interface UpdateDialogState {
    data object Idle : UpdateDialogState
    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : UpdateDialogState {
        val fraction: Float
            get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    }
    data object ReadyToInstall : UpdateDialogState
    data object NeedsInstallPermission : UpdateDialogState
    data class Failed(val message: String) : UpdateDialogState
}

/**
 * Flagship Obsidian Auto-Updater Showcase Dialog with animated aurora crest,
 * orbiting download ring, shimmering metallic CTA, live glowing progress bar,
 * and structured layered changelog cards.
 */
@Composable
fun UpdateDialog(
    visible: Boolean,
    currentVersion: String,
    releaseInfo: UpdateReleaseInfo?,
    state: UpdateDialogState,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallNow: () -> Unit,
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible && releaseInfo != null,
        enter = fadeIn(tween(200)) + scaleIn(
            initialScale = 0.90f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 340f)
        ),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.94f)
    ) {
        val info = releaseInfo ?: return@AnimatedVisibility
        val downloading = state as? UpdateDialogState.Downloading
        val isBusy = downloading != null
        val isReady = state is UpdateDialogState.ReadyToInstall
        val animProgress by animateFloatAsState(
            targetValue = downloading?.fraction ?: if (isReady) 1f else 0f,
            animationSpec = tween(durationMillis = 200, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            label = "updateDlProgress"
        )

        val infinite = rememberInfiniteTransition(label = "updaterFx")
        val orbitDeg by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing)),
            label = "crestOrbit"
        )
        val pulseAlpha by infinite.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.65f,
            animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "crestPulse"
        )
        val shimmerX by infinite.animateFloat(
            initialValue = -0.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(tween(2200, easing = CubicBezierEasing(0.35f, 0f, 0.25f, 1f))),
            label = "ctaShimmer"
        )

        val readyPop = remember { Animatable(0f) }
        LaunchedEffect(isReady) {
            if (isReady) {
                readyPop.snapTo(0f)
                readyPop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 380f))
            }
        }

        val accentColor = when (state) {
            is UpdateDialogState.Failed -> SenseiColors.StatusError
            is UpdateDialogState.NeedsInstallPermission -> Color(0xFFFBBF24)
            else -> SenseiColors.StatusReady
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.76f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (!isBusy) onDismiss()
                }
                .padding(horizontal = 18.dp, vertical = 26.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(32.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF171A21), Color(0xFF0E0E13))
                        )
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.45f), SenseiColors.HairlineBright, SenseiColors.Hairline)
                        ),
                        RoundedCornerShape(32.dp)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
            ) {
                // Soft top aurora bloom + faint drifting dust specks inside the modal card
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .align(Alignment.TopCenter)
                ) {
                    val glowR = (size.width * 0.62f).coerceAtLeast(10f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.20f * pulseAlpha + 0.06f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, 22.dp.toPx()),
                            radius = glowR
                        ),
                        radius = glowR,
                        center = Offset(size.width * 0.5f, 22.dp.toPx())
                    )
                    val rad = Math.toRadians(orbitDeg.toDouble())
                    val speckPositions = listOf(0.14f to 0.26f, 0.28f to 0.62f, 0.72f to 0.34f, 0.86f to 0.58f, 0.56f to 0.16f)
                    speckPositions.forEachIndexed { idx, (xf, yf) ->
                        val drift = sin(rad + idx * 1.3).toFloat() * 5.dp.toPx()
                        drawCircle(
                            color = Color.White.copy(alpha = 0.16f + (idx % 2) * 0.14f),
                            radius = (1.1f + (idx % 3) * 0.45f).dp.toPx(),
                            center = Offset(size.width * xf, size.height * yf + drift)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Close button top-right
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(50))
                                .background(accentColor.copy(alpha = 0.14f))
                                .border(0.8.dp, accentColor.copy(alpha = 0.48f), RoundedCornerShape(50))
                                .padding(horizontal = 11.dp, vertical = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(accentColor.copy(alpha = pulseAlpha.coerceIn(0.45f, 1f)))
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when (state) {
                                        is UpdateDialogState.Downloading -> "DOWNLOADING UPDATE"
                                        is UpdateDialogState.ReadyToInstall -> "READY TO INSTALL"
                                        is UpdateDialogState.NeedsInstallPermission -> "PERMISSION NEEDED"
                                        is UpdateDialogState.Failed -> "DOWNLOAD FAILED"
                                        UpdateDialogState.Idle -> "NEW UPDATE AVAILABLE"
                                    },
                                    color = accentColor,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.3.sp
                                )
                            }
                        }

                        if (!isBusy) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x991A1A22))
                                    .border(0.8.dp, SenseiColors.HairlineBright, CircleShape)
                                    .senseiBounceClick { onDismiss() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close update dialog",
                                    tint = SenseiColors.Silver,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Animated Orbiting Emblem Crest (morphs to live progress arc while downloading & checkmark when done!)
                    Box(
                        modifier = Modifier.size(84.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val pad = 6.dp.toPx()
                            val r = (size.minDimension - pad * 2f) / 2f
                            if (r <= 1f) return@Canvas
                            val arcTopLeft = Offset(center.x - r, center.y - r)
                            val arcSize = Size(r * 2f, r * 2f)

                            // Outer hairline dial
                            drawCircle(
                                color = SenseiColors.HairlineBright.copy(alpha = 0.45f),
                                radius = r,
                                center = center,
                                style = Stroke(width = 1.2.dp.toPx())
                            )

                            if (isBusy) {
                                drawArc(
                                    brush = Brush.sweepGradient(
                                        0f to accentColor.copy(alpha = 0.35f),
                                        0.6f to accentColor,
                                        1f to SenseiColors.Titanium
                                    ),
                                    startAngle = -90f,
                                    sweepAngle = (animProgress * 360f).coerceAtLeast(10f),
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                                )
                            } else {
                                // Orbiting metallic comet arc
                                drawArc(
                                    color = accentColor.copy(alpha = 0.65f),
                                    startAngle = orbitDeg,
                                    sweepAngle = 68f,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                                )
                                val rad = Math.toRadians((orbitDeg + 68f).toDouble())
                                val cx = center.x + (cos(rad) * r).toFloat()
                                val cy = center.y + (sin(rad) * r).toFloat()
                                drawCircle(
                                    color = SenseiColors.Titanium.copy(alpha = 0.9f),
                                    radius = 2.6.dp.toPx(),
                                    center = Offset(cx, cy)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(accentColor.copy(alpha = 0.24f), Color(0xFF14141C))
                                    )
                                )
                                .border(1.dp, accentColor.copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isBusy -> Text(
                                    text = "${(animProgress * 100f).toInt()}%",
                                    color = SenseiColors.Titanium,
                                    fontSize = 15.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                isReady -> Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(28.dp)
                                )
                                else -> Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = info.title,
                        color = SenseiColors.Titanium,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Sleek version progression chips + metadata
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF1A1A22))
                                .border(0.75.dp, SenseiColors.Hairline, RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "v${currentVersion.removePrefix("v")}",
                                color = SenseiColors.Ash,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accentColor.copy(alpha = 0.14f))
                                .border(0.85.dp, accentColor.copy(alpha = 0.50f), RoundedCornerShape(50))
                                .padding(horizontal = 11.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "v${info.versionName}",
                                color = SenseiColors.Titanium,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    val meta = buildList {
                        if (info.expectedSizeBytes > 0L) add(FormatUtils.formatBytes(info.expectedSizeBytes))
                        if (info.publishedDate.isNotBlank()) add(info.publishedDate)
                    }.joinToString("  •  ")
                    if (meta.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = meta,
                            color = SenseiColors.Pewter,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Clean Changelog header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "WHAT'S NEW",
                                color = SenseiColors.Silver,
                                fontSize = 9.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp
                            )
                        }
                        val count = info.changelogSections.sumOf { it.items.size }
                        if (count > 0) {
                            Text(
                                text = "$count update${if (count == 1) "" else "s"}",
                                color = SenseiColors.Pewter,
                                fontSize = 9.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Layered obsidian changelog cards
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 84.dp, max = 236.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (info.changelogSections.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF121218))
                                    .border(0.75.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "Bug fixes, stability improvements, and smoother animations.",
                                    color = SenseiColors.Silver,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        } else {
                            info.changelogSections.forEach { section ->
                                if (section.heading.isNotBlank() && info.changelogSections.size > 1) {
                                    Text(
                                        text = section.heading.uppercase(),
                                        color = SenseiColors.Ash,
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.3.sp,
                                        modifier = Modifier.padding(top = 4.dp, start = 2.dp)
                                    )
                                }
                                section.items.forEach { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = if (item.isSubItem) 14.dp else 0.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color(0xFF13131A))
                                            .border(0.75.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 5.dp)
                                                .size(if (item.isSubItem) 5.dp else 6.dp)
                                                .clip(CircleShape)
                                                .background(if (item.isSubItem) SenseiColors.Pewter else accentColor)
                                        )
                                        Spacer(modifier = Modifier.width(9.dp))
                                        Text(
                                            text = buildAnnotatedString {
                                                if (item.title.isNotBlank()) {
                                                    withStyle(
                                                        SpanStyle(
                                                            color = SenseiColors.Titanium,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    ) {
                                                        append(item.title)
                                                        if (item.detail.isNotBlank()) append(" — ")
                                                    }
                                                }
                                                if (item.detail.isNotBlank()) {
                                                    withStyle(SpanStyle(color = SenseiColors.Silver.copy(alpha = 0.88f))) {
                                                        append(item.detail)
                                                    }
                                                }
                                            },
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Live Download Bar / Callouts
                    when (state) {
                        is UpdateDialogState.Downloading -> {
                            Spacer(modifier = Modifier.height(14.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = buildString {
                                            append(FormatUtils.formatBytes(state.downloadedBytes))
                                            if (state.totalBytes > 0L) append(" / ${FormatUtils.formatBytes(state.totalBytes)}")
                                        },
                                        color = SenseiColors.Silver,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    if (state.speedBytesPerSec > 0L) {
                                        Text(
                                            text = FormatUtils.formatSpeed(state.speedBytesPerSec),
                                            color = accentColor,
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(SenseiColors.Charcoal)
                                        .border(0.6.dp, SenseiColors.Hairline, RoundedCornerShape(50))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(animProgress.coerceIn(0.03f, 1f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(50))
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(accentColor.copy(alpha = 0.72f), accentColor, SenseiColors.Titanium)
                                                )
                                            )
                                    )
                                }
                            }
                        }
                        is UpdateDialogState.NeedsInstallPermission -> {
                            Spacer(modifier = Modifier.height(12.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0x1FF59E0B))
                                    .border(0.8.dp, Color(0x55F59E0B), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = "Enable \"Install unknown apps\" for Sensei Share, then tap Install Update below.",
                                    color = Color(0xFFFDE68A),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                        is UpdateDialogState.ReadyToInstall -> {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Downloaded safely! Installs right over your current version without losing history.",
                                color = accentColor,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                        is UpdateDialogState.Failed -> {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = state.message,
                                color = SenseiColors.StatusError,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                        UpdateDialogState.Idle -> {}
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Shimmering Primary Action Buttons
                    when (state) {
                        is UpdateDialogState.Downloading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(SenseiColors.Charcoal)
                                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(16.dp))
                                    .senseiBounceClick { onCancelDownload() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "CANCEL DOWNLOAD",
                                    color = SenseiColors.Titanium,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
                                )
                            }
                        }
                        is UpdateDialogState.ReadyToInstall,
                        is UpdateDialogState.NeedsInstallPermission -> {
                            ShimmerActionButton(
                                text = "INSTALL UPDATE",
                                bgColor = SenseiColors.StatusReady,
                                shimmerPos = shimmerX,
                                onClick = onInstallNow
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(SenseiColors.Graphite)
                                    .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(13.dp))
                                    .senseiBounceClick { onDismiss() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "LATER",
                                    color = SenseiColors.Silver,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        else -> {
                            ShimmerActionButton(
                                text = if (state is UpdateDialogState.Failed) "RETRY DOWNLOAD" else "DOWNLOAD & INSTALL",
                                bgColor = SenseiColors.Titanium,
                                shimmerPos = shimmerX,
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = SenseiColors.Obsidian,
                                        modifier = Modifier.size(17.dp)
                                    )
                                },
                                onClick = onStartDownload
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(SenseiColors.Graphite)
                                        .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(13.dp))
                                        .senseiBounceClick { onSkipVersion() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "SKIP VERSION",
                                        color = SenseiColors.Ash,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(SenseiColors.Charcoal)
                                        .border(0.8.dp, SenseiColors.HairlineBright, RoundedCornerShape(13.dp))
                                        .senseiBounceClick { onDismiss() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "LATER",
                                        color = SenseiColors.Silver,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShimmerActionButton(
    text: String,
    bgColor: Color,
    shimmerPos: Float,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .senseiBounceClick { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bandW = size.width * 0.34f
            val startX = (size.width + bandW) * shimmerPos - bandW
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent),
                    startX = startX,
                    endX = startX + bandW
                )
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                icon()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = SenseiColors.Obsidian,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.25.sp
            )
        }
    }
}
