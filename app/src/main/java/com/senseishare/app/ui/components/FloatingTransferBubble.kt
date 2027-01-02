package com.senseishare.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.TransferProgress
import com.senseishare.app.model.TransferStatus
import com.senseishare.app.theme.SenseiColors

/**
 * Compact obsidian floating transfer pill displayed right above the bottom dock
 * when the user minimizes an active transfer to browse other tabs freely.
 */
@Composable
fun FloatingTransferBubble(
    progress: TransferProgress?,
    visible: Boolean,
    onExpand: () -> Unit,
    onDismissOrCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible && progress != null,
        enter = fadeIn(tween(180)) + slideInVertically(
            initialOffsetY = { it / 2 },
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 360f)
        ),
        exit = fadeOut(tween(140)) + slideOutVertically(targetOffsetY = { it / 2 }),
        modifier = modifier
    ) {
        val state = progress ?: return@AnimatedVisibility
        val isDone = state.status != TransferStatus.ACTIVE && state.status != TransferStatus.CONNECTING
        val frac by animateFloatAsState(
            targetValue = state.fraction,
            animationSpec = tween(220, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            label = "bubbleFraction"
        )
        val accent = when (state.status) {
            TransferStatus.COMPLETED -> SenseiColors.StatusReady
            TransferStatus.FAILED -> SenseiColors.StatusError
            else -> SenseiColors.Titanium
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xF5191A22), Color(0xF5111116))
                    )
                )
                .border(1.dp, accent.copy(alpha = 0.38f), RoundedCornerShape(22.dp))
                .senseiBounceClick(scaleDown = 0.98f) { onExpand() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Mini live progress ring
            Box(
                modifier = Modifier.size(36.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 3.dp.toPx()
                    drawCircle(
                        color = SenseiColors.Charcoal,
                        style = Stroke(width = strokeW)
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = if (state.status == TransferStatus.CONNECTING) 90f else (360f * frac).coerceAtLeast(10f),
                        useCenter = false,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }
                if (state.status == TransferStatus.COMPLETED) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = SenseiColors.StatusReady,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text(
                        text = if (state.status == TransferStatus.CONNECTING) "••" else "${(frac * 100f).toInt()}%",
                        color = SenseiColors.Titanium,
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.currentFileName,
                    color = SenseiColors.Titanium,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when (state.status) {
                        TransferStatus.COMPLETED -> "Complete • Tap to view files"
                        TransferStatus.FAILED -> "Failed • Tap for details"
                        TransferStatus.CANCELLED -> "Cancelled"
                        TransferStatus.CONNECTING -> "Connecting to ${state.peerName}…"
                        TransferStatus.ACTIVE -> "${FormatUtils.formatSpeed(state.speedBytesPerSec)} • File ${state.currentFileIndex}/${state.totalFiles}"
                    },
                    color = if (state.status == TransferStatus.COMPLETED) SenseiColors.StatusReady else SenseiColors.Pewter,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.Rounded.OpenInFull,
                contentDescription = "Expand transfer",
                tint = SenseiColors.Ash,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF23232C))
                    .senseiBounceClick { onDismissOrCancel() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = if (isDone) "Dismiss" else "Cancel",
                    tint = SenseiColors.Silver,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
