package com.senseishare.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
        enter = fadeIn(tween(180)) + scaleIn(
            initialScale = 0.92f,
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 360f)
        ),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.94f)
    ) {
        val info = releaseInfo ?: return@AnimatedVisibility
        val downloading = state as? UpdateDialogState.Downloading
        val isBusy = downloading != null
        val animProgress by animateFloatAsState(
            targetValue = downloading?.fraction ?: if (state is UpdateDialogState.ReadyToInstall) 1f else 0f,
            animationSpec = tween(durationMillis = 200, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            label = "updateDlProgress"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (!isBusy) onDismiss()
                }
                .padding(horizontal = 18.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF15151C), SenseiColors.Carbon)
                        )
                    )
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(30.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .padding(22.dp)
            ) {
                // Header row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background(SenseiColors.StatusReady.copy(alpha = 0.14f))
                                .border(1.dp, SenseiColors.StatusReady.copy(alpha = 0.45f), RoundedCornerShape(15.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = SenseiColors.StatusReady,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(SenseiColors.StatusReady.copy(alpha = 0.14f))
                                    .border(0.75.dp, SenseiColors.StatusReady.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .padding(horizontal = 8.dp, vertical = 2.5.dp)
                            ) {
                                Text(
                                    text = "UPDATE AVAILABLE",
                                    color = SenseiColors.StatusReady,
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
                                )
                            }
                            Text(
                                text = info.title,
                                color = SenseiColors.Titanium,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (!isBusy) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(SenseiColors.Graphite)
                                .border(1.dp, SenseiColors.Hairline, CircleShape)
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

                // Version progression pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SenseiColors.Graphite)
                        .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "v${currentVersion.removePrefix("v")}",
                            color = SenseiColors.Ash,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = SenseiColors.StatusReady,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "v${info.versionName}",
                            color = SenseiColors.Titanium,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    val meta = buildList {
                        if (info.expectedSizeBytes > 0L) add(FormatUtils.formatBytes(info.expectedSizeBytes))
                        if (info.publishedDate.isNotBlank()) add(info.publishedDate)
                    }.joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            color = SenseiColors.Pewter,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Clean scrollable Changelog
                Text(
                    text = "CHANGELOG",
                    color = SenseiColors.Pewter,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp
                )
                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 90.dp, max = 260.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0E0E13))
                        .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(16.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (info.changelogSections.isEmpty()) {
                        Text(
                            text = "Bug fixes, stability improvements, and smoother animations.",
                            color = SenseiColors.Silver,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    } else {
                        info.changelogSections.forEach { section ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (section.heading.isNotBlank()) {
                                    Text(
                                        text = section.heading.uppercase(),
                                        color = SenseiColors.Ash,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.2.sp
                                    )
                                }
                                section.items.forEach { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = if (item.isSubItem) 14.dp else 0.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 6.dp)
                                                .size(if (item.isSubItem) 4.dp else 5.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (item.isSubItem) SenseiColors.Pewter else SenseiColors.StatusReady
                                                )
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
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
                                                        if (item.detail.isNotBlank()) append(": ")
                                                    }
                                                }
                                                if (item.detail.isNotBlank()) {
                                                    withStyle(SpanStyle(color = SenseiColors.Silver.copy(alpha = 0.88f))) {
                                                        append(item.detail)
                                                    }
                                                }
                                            },
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Live Download Progress / Status Callout
                when (state) {
                    is UpdateDialogState.Downloading -> {
                        Spacer(modifier = Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Downloading… ${(animProgress * 100f).toInt()}%",
                                    color = SenseiColors.Titanium,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = buildString {
                                        append(FormatUtils.formatBytes(state.downloadedBytes))
                                        if (state.totalBytes > 0L) {
                                            append(" / ${FormatUtils.formatBytes(state.totalBytes)}")
                                        }
                                        if (state.speedBytesPerSec > 0L) {
                                            append(" • ${FormatUtils.formatSpeed(state.speedBytesPerSec)}")
                                        }
                                    },
                                    color = SenseiColors.Pewter,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(SenseiColors.Charcoal)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(animProgress.coerceIn(0.02f, 1f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(SenseiColors.StatusReady.copy(alpha = 0.75f), SenseiColors.Titanium)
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
                                text = "Allow \"Install unknown apps\" for Sensei Share in Android Settings, then tap Install Update below.",
                                color = Color(0xFFFDE68A),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                    is UpdateDialogState.ReadyToInstall -> {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "APK downloaded and ready. Tap Install Update to upgrade seamlessly without losing your history.",
                            color = SenseiColors.StatusReady,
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

                // Primary CTA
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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(SenseiColors.StatusReady)
                                .senseiBounceClick { onInstallNow() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "INSTALL UPDATE",
                                color = SenseiColors.Obsidian,
                                fontSize = 12.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.4.sp
                            )
                        }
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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(SenseiColors.Titanium)
                                .senseiBounceClick { onStartDownload() },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = SenseiColors.Obsidian,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (state is UpdateDialogState.Failed) "RETRY DOWNLOAD" else "DOWNLOAD & INSTALL",
                                    color = SenseiColors.Obsidian,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
                                )
                            }
                        }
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
