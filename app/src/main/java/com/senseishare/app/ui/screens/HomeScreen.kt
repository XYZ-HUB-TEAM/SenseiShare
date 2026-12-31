package com.senseishare.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.NearbyPeer
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferHistoryRecord
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.ui.components.SenseiMetallicMark
import com.senseishare.app.ui.components.rememberBreathingFloat
import com.senseishare.app.ui.components.senseiBounceClick
import com.senseishare.app.ui.components.senseiEntrance

/**
 * Clean, calm, flagship obsidian Home screen for Sensei Share:
 * - Matte obsidian backdrop with subtle ambient top glow (zero visual clutter)
 * - Clean header with logo mark, device status dot & Settings button
 * - Slim segmented mode pill (Wi-Fi | Hotspot | Web Link)
 * - Sculptural obsidian emblem pedestal with one gentle pulsing readiness halo
 * - Balanced Send / Receive action cards
 * - Compact horizontal Nearby Rail & Last-Drop / Telemetry bar
 */
@Composable
fun HomeScreen(
    deviceName: String,
    activeMode: ShareMode,
    wifiConnected: Boolean,
    hotspotActive: Boolean,
    isScanning: Boolean,
    peers: List<NearbyPeer>,
    queuedCount: Int,
    recentRecord: TransferHistoryRecord?,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit,
    onSelectQuickMode: (ShareMode) -> Unit,
    onPeerTap: (NearbyPeer) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val haloBreath = rememberBreathingFloat(min = 0.96f, max = 1.14f, durationMillis = 2800)

    Box(modifier = Modifier.fillMaxSize()) {
        // Calm matte obsidian stage with single soft radial top glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = SenseiColors.Obsidian)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF1E1E24).copy(alpha = 0.55f),
                        Color(0xFF0E0E12).copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.28f),
                    radius = size.width * 0.72f
                ),
                center = Offset(size.width * 0.5f, size.height * 0.28f),
                radius = size.width * 0.78f
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 16.dp, bottom = 108.dp, start = 20.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Minimalist Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .senseiEntrance(delayMillis = 0, offsetYDp = 10f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SenseiMetallicMark(size = 32.dp, glowAlpha = 0.05f)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Sensei Share",
                                color = SenseiColors.Titanium,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.2.sp
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (wifiConnected || hotspotActive) SenseiColors.StatusReady
                                            else SenseiColors.Pewter
                                        )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = deviceName,
                                    color = SenseiColors.Pewter,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF141418))
                            .border(0.8.dp, Color(0x22FFFFFF), CircleShape)
                            .senseiBounceClick { onOpenSettings() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 2. Slim Segmented Mode Switcher (exact inner-track slider)
            item {
                val modes = listOf(
                    ShareMode.WIFI_LAN to "Wi-Fi",
                    ShareMode.HOTSPOT to "Hotspot",
                    ShareMode.BROWSER to "Web Link"
                )
                val selectedIdx = when {
                    hotspotActive || activeMode == ShareMode.HOTSPOT -> 1
                    activeMode == ShareMode.BROWSER -> 2
                    else -> 0
                }
                val animIdx by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = selectedIdx.toFloat(),
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f),
                    label = "homeModeIdx"
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .senseiEntrance(delayMillis = 40, offsetYDp = 12f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF101014))
                            .border(0.8.dp, Color(0x1EFFFFFF), RoundedCornerShape(50))
                            .padding(3.dp)
                    ) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val segW = maxWidth / 3f

                            Box(
                                modifier = Modifier
                                    .width(segW)
                                    .fillMaxHeight()
                                    .graphicsLayer {
                                        translationX = animIdx * segW.toPx()
                                    }
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFF232329))
                                    .border(0.75.dp, Color(0x2AFFFFFF), RoundedCornerShape(50))
                            )

                            Row(modifier = Modifier.fillMaxSize()) {
                                modes.forEachIndexed { idx, (mode, label) ->
                                    val isSel = idx == selectedIdx
                                    val textCol by animateColorAsState(
                                        targetValue = if (isSel) SenseiColors.Titanium else SenseiColors.Pewter,
                                        animationSpec = tween(180),
                                        label = "modeLabelCol"
                                    )
                                    val icon = when (mode) {
                                        ShareMode.WIFI_LAN -> Icons.Rounded.Wifi
                                        ShareMode.HOTSPOT -> Icons.Rounded.WifiTethering
                                        ShareMode.BROWSER -> Icons.Rounded.Language
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .senseiBounceClick(scaleDown = 0.95f) { onSelectQuickMode(mode) },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = textCol,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = label,
                                            color = textCol,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Clean Center Emblem Pedestal with Gentle Readiness Halo
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .senseiEntrance(delayMillis = 80, offsetYDp = 16f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(188.dp)
                            .senseiBounceClick(scaleDown = 0.95f) { onSendClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        // Single subtle breathing outer halo ring
                        Box(
                            modifier = Modifier
                                .size(164.dp)
                                .graphicsLayer {
                                    scaleX = haloBreath
                                    scaleY = haloBreath
                                    alpha = if (isScanning || hotspotActive) {
                                        (1.24f - haloBreath).coerceIn(0.08f, 0.28f)
                                    } else {
                                        0.08f
                                    }
                                }
                                .clip(CircleShape)
                                .border(1.dp, SenseiColors.Silver, CircleShape)
                        )

                        // Static whisper hairline ring
                        Box(
                            modifier = Modifier
                                .size(144.dp)
                                .clip(CircleShape)
                                .border(0.75.dp, Color(0x16FFFFFF), CircleShape)
                        )

                        // Sculpted matte carbon center disc
                        Box(
                            modifier = Modifier
                                .size(120.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(Color(0xFF1E1E24), Color(0xFF0E0E11))
                                    )
                                )
                                .border(
                                    0.9.dp,
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0x32FFFFFF), Color(0x0DFFFFFF))
                                    ),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            SenseiMetallicMark(
                                size = 82.dp,
                                glowAlpha = 0.10f,
                                shimmerActive = hotspotActive || isScanning
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = when {
                            hotspotActive -> "Offline Hotspot Active"
                            peers.isNotEmpty() -> "${peers.size} device${if (peers.size == 1) "" else "s"} ready nearby"
                            wifiConnected -> "Ready to share on Wi-Fi"
                            else -> "Tap Hotspot to share offline"
                        },
                        color = SenseiColors.Titanium,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = when {
                            hotspotActive -> "No router or mobile data required"
                            wifiConnected -> "Direct local speed • Verified transfer"
                            else -> "Zero internet needed with Hotspot mode"
                        },
                        color = SenseiColors.Pewter,
                        fontSize = 12.sp
                    )
                }
            }

            // 4. Clean Dual Primary Action Cards
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .senseiEntrance(delayMillis = 120, offsetYDp = 16f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(82.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(SenseiColors.Titanium)
                            .senseiBounceClick { onSendClick() }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(SenseiColors.Obsidian),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = null,
                                tint = SenseiColors.Titanium,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Send",
                                color = SenseiColors.Obsidian,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (queuedCount > 0) "$queuedCount queued" else "Pick files",
                                color = Color(0xFF52525B),
                                fontSize = 11.5.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(82.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(0xFF141418))
                            .border(0.8.dp, Color(0x24FFFFFF), RoundedCornerShape(22.dp))
                            .senseiBounceClick { onReceiveClick() }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF23232A)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                tint = SenseiColors.Titanium,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Receive",
                                color = SenseiColors.Titanium,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Scan QR",
                                color = SenseiColors.Ash,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }

            // 5. Compact Horizontal Nearby Devices Rail
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .senseiEntrance(delayMillis = 160, offsetYDp = 16f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "NEARBY DEVICES",
                            color = SenseiColors.Pewter,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.6.sp
                        )
                        Text(
                            text = if (peers.isEmpty()) "Listening…" else "${peers.size} found",
                            color = SenseiColors.Ash,
                            fontSize = 11.sp
                        )
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(62.dp)
                                    .senseiBounceClick { onReceiveClick() }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF131317))
                                        .border(0.8.dp, Color(0x22FFFFFF), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Radar,
                                        contentDescription = "Radar",
                                        tint = SenseiColors.Silver,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Radar",
                                    color = SenseiColors.Ash,
                                    fontSize = 10.5.sp
                                )
                            }
                        }

                        if (peers.isEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(Color(0xFF101014))
                                        .border(0.8.dp, Color(0x16FFFFFF), RoundedCornerShape(24.dp))
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Open Sensei Share on nearby phone or use QR / Web Link",
                                        color = SenseiColors.Pewter,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowOutward,
                                        contentDescription = null,
                                        tint = SenseiColors.Smoke,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        } else {
                            items(peers, key = { it.id }) { peer ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(70.dp)
                                        .senseiBounceClick { onPeerTap(peer) }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF23232A))
                                            .border(0.9.dp, Color(0x36FFFFFF), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = peer.name.take(1).uppercase(),
                                            color = SenseiColors.Titanium,
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = peer.name,
                                        color = SenseiColors.Titanium,
                                        fontSize = 10.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. Clean Last-Drop / Telemetry Strip
            item {
                if (recentRecord != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .senseiEntrance(delayMillis = 200, offsetYDp = 14f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF101014))
                            .border(0.8.dp, Color(0x1CFFFFFF), RoundedCornerShape(18.dp))
                            .senseiBounceClick { onOpenHistory() }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF1B1B21)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (recentRecord.direction == TransferDirection.SENT) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                tint = SenseiColors.Silver,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = recentRecord.fileName,
                                color = SenseiColors.Titanium,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${recentRecord.peerName} • ${FormatUtils.formatBytes(recentRecord.sizeBytes)} • ${FormatUtils.formatRelativeTime(recentRecord.timestampMs)}",
                                color = SenseiColors.Pewter,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = SenseiColors.Pewter,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .senseiEntrance(delayMillis = 200, offsetYDp = 14f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF0E0E12))
                            .border(0.8.dp, Color(0x16FFFFFF), RoundedCornerShape(16.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CleanMetaChip("VERIFY", "CRC32")
                        CleanMetaDivider()
                        CleanMetaChip("RESUME", "RANGE HTTP")
                        CleanMetaDivider()
                        CleanMetaChip("ARCHIVE", "AUTO ZIP")
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanMetaChip(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = SenseiColors.Smoke,
            fontSize = 8.5.sp,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.4.sp
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = SenseiColors.Silver,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun CleanMetaDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(22.dp)
            .background(Color(0x18FFFFFF))
    )
}
