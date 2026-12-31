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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.model.HotspotCredentials
import com.senseishare.app.model.SharePayload
import com.senseishare.app.qr.QrScannerView
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.ui.components.SenseiMetallicMark
import com.senseishare.app.ui.components.SenseiRadarPulse
import com.senseishare.app.ui.components.senseiBounceClick
import com.senseishare.app.ui.components.senseiEntrance

@Composable
fun ReceiveScreen(
    deviceName: String,
    cameraPermissionGranted: Boolean,
    scanPaused: Boolean = false,
    scannerResetKey: Int = 0,
    onRequestCameraPermission: () -> Unit,
    onPayloadScanned: (SharePayload) -> Unit,
    onWifiQrScanned: (HotspotCredentials) -> Unit,
    onShowMessage: (String) -> Unit
) {
    var manualInput by remember { mutableStateOf("") }
    var scannerActive by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF101014), SenseiColors.Obsidian)
                )
            ),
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

                // Toggle between Camera QR and Radar Waiting mode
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

        // CameraX QR Viewfinder OR Radar Wait Hub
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
                                val parsed = SharePayload.parse(raw)
                                val wifi = if (parsed == null) HotspotCredentials.parseWifiQr(raw) else null
                                when {
                                    parsed != null -> onPayloadScanned(parsed)
                                    wifi != null -> onWifiQrScanned(wifi)
                                    else -> onShowMessage("Unrecognized QR — scan a Sensei Share or Wi-Fi QR")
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
                        .height(320.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(SenseiColors.Carbon)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(28.dp)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    SenseiRadarPulse(active = true, modifier = Modifier.size(210.dp)) {
                        SenseiMetallicMark(size = 64.dp, glowAlpha = 0.14f, shimmerActive = false)
                    }
                    Text(
                        text = "Visible as \"$deviceName\"",
                        color = SenseiColors.Titanium,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Ready to accept incoming drops",
                        color = SenseiColors.Pewter,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Manual IP / Browser Link Connector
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
                        text = "MANUAL LINK OR IP",
                        color = SenseiColors.Pewter,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.5.sp
                    )
                }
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
                                text = "192.168.43.1:47561",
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
                                val parsed = SharePayload.parse(manualInput)
                                if (parsed != null) {
                                    onPayloadScanned(parsed)
                                } else {
                                    onShowMessage("Enter a valid http:// link or IP:port")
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
