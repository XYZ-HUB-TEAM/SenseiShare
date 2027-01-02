package com.senseishare.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.model.HotspotCredentials
import com.senseishare.app.model.NearbyPeer
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharePayload
import com.senseishare.app.qr.QrScannerView
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.theme.SenseiFontFamily
import com.senseishare.app.ui.components.SenseiMetallicMark
import com.senseishare.app.ui.components.SenseiRadarPulse
import com.senseishare.app.ui.components.senseiBounceClick
import com.senseishare.app.ui.components.senseiEntrance

@Composable
fun ReceiveScreen(
    deviceName: String,
    cameraPermissionGranted: Boolean,
    peers: List<NearbyPeer> = emptyList(),
    wifiConnected: Boolean = true,
    hotspotActive: Boolean = false,
    isSubnetProbing: Boolean = false,
    scanPaused: Boolean = false,
    scannerResetKey: Int = 0,
    wormholeServerUrl: String = "",
    trustedPeerNames: Set<String> = emptySet(),
    onRequestCameraPermission: () -> Unit,
    onPayloadScanned: (SharePayload) -> Unit,
    onWifiQrScanned: (HotspotCredentials) -> Unit,
    onWormholeJoin: (com.senseishare.app.network.WormholeTarget) -> Unit = {},
    onPeerTap: (NearbyPeer) -> Unit = {},
    onToggleTrustedPeer: (String) -> Unit = {},
    onRefreshRadar: () -> Unit = {},
    onOpenWifiSettings: () -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    var manualInput by remember { mutableStateOf("") }
    var scannerActive by remember { mutableStateOf(true) }
    val networkReady = wifiConnected || hotspotActive

    // Fire a real discovery burst + LAN sweep immediately when opening Radar mode
    LaunchedEffect(scannerActive) {
        if (!scannerActive) {
            onRefreshRadar()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(top = 18.dp, bottom = 114.dp, start = 20.dp, end = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .senseiEntrance(0),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "RECEIVE DROP",
                        color = SenseiColors.Pewter,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Scan or Listen",
                        color = SenseiColors.Titanium,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Toggle between Camera QR and Live Radar mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SenseiColors.Graphite)
                        .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(50))
                        .senseiBounceClick { scannerActive = !scannerActive }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (scannerActive) Icons.Rounded.Radar else Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = SenseiColors.Titanium,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (scannerActive) "RADAR" else "SCAN QR",
                            color = SenseiColors.Titanium,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // CameraX QR Viewfinder OR Live Interactive Radar Hub
        item {
            if (scannerActive) {
                if (cameraPermissionGranted) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QrScannerView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(340.dp)
                                .senseiEntrance(70),
                            scanPaused = scanPaused,
                            resetKey = scannerResetKey,
                            onQrDetected = { raw ->
                                val wh = com.senseishare.app.network.WormholeProtocol.parseWormholeInput(
                                    raw,
                                    wormholeServerUrl
                                )
                                val parsed = if (wh == null) SharePayload.parse(raw) else null
                                val wifi = if (wh == null && parsed == null) HotspotCredentials.parseWifiQr(raw) else null
                                when {
                                    wh != null -> onWormholeJoin(wh)
                                    parsed != null -> onPayloadScanned(parsed)
                                    wifi != null -> onWifiQrScanned(wifi)
                                    else -> onShowMessage("Unrecognized QR — scan a Sensei Share, Wormhole, or Wi-Fi QR")
                                }
                            }
                        )
                        Text(
                            text = "Tap preview to focus • Supports App QR & Wi-Fi QR",
                            color = SenseiColors.Pewter,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                            .senseiEntrance(70)
                            .clip(RoundedCornerShape(28.dp))
                            .background(SenseiColors.Carbon)
                            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(28.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Camera needed for QR scanning",
                            color = SenseiColors.Titanium,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Everything runs offline with zero cloud uploads.",
                            color = SenseiColors.Pewter,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SenseiColors.Titanium)
                                .senseiBounceClick { onRequestCameraPermission() }
                                .padding(horizontal = 24.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = "ENABLE CAMERA",
                                color = SenseiColors.Obsidian,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(SenseiColors.Carbon)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(28.dp))
                        .padding(vertical = 18.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!networkReady) {
                        Spacer(modifier = Modifier.height(18.dp))
                        Icon(
                            imageVector = Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Wi-Fi or Hotspot is off",
                            color = SenseiColors.Titanium,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Connect both phones to the same Wi-Fi (or a Hotspot) so the radar can find nearby devices.",
                            color = SenseiColors.Pewter,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SenseiColors.Titanium)
                                .senseiBounceClick { onOpenWifiSettings() }
                                .padding(horizontal = 22.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "OPEN WI-FI",
                                color = SenseiColors.Obsidian,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    } else {
                        SenseiRadarPulse(
                            active = true,
                            peers = peers,
                            onPeerClick = onPeerTap,
                            onPulseTap = onRefreshRadar,
                            modifier = Modifier.size(248.dp)
                        ) {
                            SenseiMetallicMark(size = 58.dp, glowAlpha = 0.14f, shimmerActive = false)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when {
                                peers.isNotEmpty() -> "${peers.size} phone${if (peers.size == 1) "" else "s"} spotted nearby"
                                isSubnetProbing -> "Sweeping local network…"
                                else -> "Visible as \"$deviceName\""
                            },
                            color = SenseiColors.Titanium,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = when {
                                peers.isNotEmpty() -> "Tap a device blip or card below to send"
                                else -> "NSD + UDP + LAN ping active • Tap logo to pulse"
                            },
                            color = SenseiColors.Pewter,
                            fontSize = 11.5.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SenseiColors.Graphite)
                                .border(0.8.dp, SenseiColors.HairlineBright, RoundedCornerShape(50))
                                .senseiBounceClick { onRefreshRadar() }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Scan again",
                                tint = SenseiColors.Titanium,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSubnetProbing) "SCANNING…" else "SCAN AGAIN",
                                color = SenseiColors.Titanium,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.1.sp
                            )
                        }

                        if (peers.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val sortedPeers = remember(peers, trustedPeerNames) {
                                    peers.sortedByDescending { p ->
                                        trustedPeerNames.any { it.equals(p.name, ignoreCase = true) }
                                    }
                                }
                                sortedPeers.forEach { peer ->
                                    val isTrusted = trustedPeerNames.any { it.equals(peer.name, ignoreCase = true) }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color(0xFF16161C))
                                            .border(
                                                0.75.dp,
                                                if (isTrusted) SenseiColors.StatusReady.copy(alpha = 0.45f) else Color(0x1EFFFFFF),
                                                RoundedCornerShape(14.dp)
                                            )
                                            .senseiBounceClick { onPeerTap(peer) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF25252E)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = peer.name.take(1).uppercase(),
                                                fontFamily = SenseiFontFamily,
                                                color = SenseiColors.Titanium,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = peer.name,
                                                fontFamily = SenseiFontFamily,
                                                color = SenseiColors.Titanium,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = (if (isTrusted) "★ Trusted • " else "") +
                                                    "${peer.host} • ${if (peer.mode == ShareMode.HOTSPOT) "Hotspot" else "Wi-Fi"}",
                                                fontFamily = SenseiFontFamily,
                                                color = if (isTrusted) SenseiColors.StatusReady else SenseiColors.Pewter,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(if (isTrusted) SenseiColors.StatusReady.copy(alpha = 0.16f) else Color(0xFF1F1F28))
                                                .senseiBounceClick { onToggleTrustedPeer(peer.name) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (isTrusted) "★" else "☆",
                                                color = if (isTrusted) SenseiColors.StatusReady else SenseiColors.Ash,
                                                fontSize = 14.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(SenseiColors.Titanium)
                                                .padding(horizontal = 12.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = "Send",
                                                color = SenseiColors.Obsidian,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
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

        // Unified Wormhole 6-Digit Code / Link / Local IP Connector
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .senseiEntrance(140)
                    .clip(RoundedCornerShape(22.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(22.dp))
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = SenseiColors.Silver,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "WORMHOLE CODE  •  LINK  •  IP",
                        color = SenseiColors.Pewter,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.4.sp
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Enter a 6-digit remote Wormhole code, paste a share link, or enter a local IP:port",
                    color = SenseiColors.Smoke,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (manualInput.isEmpty()) {
                            Text(
                                text = "482 910  or  https://…",
                                color = SenseiColors.Smoke,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        BasicTextField(
                            value = manualInput,
                            onValueChange = { manualInput = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = SenseiColors.Titanium,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace
                            ),
                            cursorBrush = SolidColor(SenseiColors.Titanium),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SenseiColors.Titanium)
                            .senseiBounceClick {
                                val wh = com.senseishare.app.network.WormholeProtocol.parseWormholeInput(
                                    manualInput,
                                    wormholeServerUrl
                                )
                                if (wh != null) {
                                    onWormholeJoin(wh)
                                } else {
                                    val parsed = SharePayload.parse(manualInput)
                                    if (parsed != null) {
                                        onPayloadScanned(parsed)
                                    } else {
                                        onShowMessage("Enter a 6-digit code, Wormhole link, or local IP:port")
                                    }
                                }
                            }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "JOIN",
                            color = SenseiColors.Obsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                    }
                }
            }
        }
    }
}
