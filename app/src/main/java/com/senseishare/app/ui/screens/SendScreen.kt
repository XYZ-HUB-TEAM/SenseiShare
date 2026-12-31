package com.senseishare.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.R
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.HotspotCredentials
import com.senseishare.app.model.NearbyPeer
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharePayload
import com.senseishare.app.model.SharedFileItem
import com.senseishare.app.qr.QrCodeGenerator
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.ui.components.MediaThumbnail
import com.senseishare.app.ui.components.senseiBounceClick
import com.senseishare.app.ui.components.senseiEntrance

@Composable
fun SendScreen(
    files: List<SharedFileItem>,
    peers: List<NearbyPeer>,
    sharePayload: SharePayload?,
    activeMode: ShareMode,
    hotspotCreds: HotspotCredentials?,
    hotspotMessage: String?,
    hotspotStarting: Boolean = false,
    hotspotError: Boolean = false,
    onPickFiles: () -> Unit,
    onPickMedia: () -> Unit,
    onPickApps: () -> Unit = {},
    onRemoveFile: (SharedFileItem) -> Unit,
    onClearQueue: () -> Unit,
    onSelectMode: (ShareMode) -> Unit,
    onOpenWifiSettings: () -> Unit = {},
    onSendToPeer: (NearbyPeer) -> Unit,
    onShowToast: (String) -> Unit
) {
    val context = LocalContext.current
    var showWifiQr by remember(hotspotCreds?.ssid) { mutableStateOf(false) }

    val emblemBitmap = remember(context) {
        try {
            BitmapFactory.decodeResource(context.resources, R.drawable.sensei_emblem_transparent)
        } catch (_: Exception) {
            null
        }
    }

    val totalBytes = remember(files) { files.sumOf { it.sizeBytes } }

    // QR contents switch cleanly between Sensei/Browser Link QR and standard Wi-Fi join QR
    val qrContent = remember(sharePayload, hotspotCreds, showWifiQr) {
        when {
            showWifiQr && hotspotCreds != null -> hotspotCreds.toWifiQrString()
            sharePayload != null -> sharePayload.toJsonString()
            else -> null
        }
    }
    val badgeType = if (showWifiQr && hotspotCreds != null) {
        QrCodeGenerator.CenterBadge.WIFI_ICON
    } else {
        QrCodeGenerator.CenterBadge.SENSEI_EMBLEM
    }

    val qrBitmap: Bitmap? by androidx.compose.runtime.produceState<Bitmap?>(
        initialValue = null,
        key1 = qrContent,
        key2 = badgeType
    ) {
        value = if (qrContent == null) {
            null
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                QrCodeGenerator.generate(
                    content = qrContent,
                    sizePx = 680,
                    centerLogo = emblemBitmap,
                    badge = badgeType
                )
            }
        }
    }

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
            Column(modifier = Modifier.senseiEntrance(0)) {
                Text(
                    text = "SEND DROP",
                    color = SenseiColors.Pewter,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Select & Share",
                    color = SenseiColors.Titanium,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Sliding Hybrid Mode Toggle: Wi-Fi/Browser vs Offline Hotspot (exact inner-track slider)
        item {
            val isHotspot = activeMode == ShareMode.HOTSPOT
            val slideIdxState = androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (isHotspot) 1f else 0f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 380f),
                label = "sendModeSlide"
            )
            val wifiTint by androidx.compose.animation.animateColorAsState(
                targetValue = if (!isHotspot) SenseiColors.Obsidian else SenseiColors.Ash,
                animationSpec = tween(160),
                label = "wifiModeTint"
            )
            val hsTint by androidx.compose.animation.animateColorAsState(
                targetValue = if (isHotspot) SenseiColors.Obsidian else SenseiColors.Ash,
                animationSpec = tween(160),
                label = "hsModeTint"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .senseiEntrance(30)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(16.dp))
                    .padding(4.dp)
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val half = maxWidth / 2f
                    Box(
                        modifier = Modifier
                            .width(half)
                            .fillMaxHeight()
                            .graphicsLayer {
                                translationX = slideIdxState.value * half.toPx()
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(SenseiColors.Titanium)
                    )
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .senseiBounceClick(scaleDown = 0.95f) { onSelectMode(ShareMode.WIFI_LAN) },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = wifiTint,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Wi-Fi / Browser",
                                    color = wifiTint,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .senseiBounceClick(scaleDown = 0.95f) { onSelectMode(ShareMode.HOTSPOT) },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.WifiTethering,
                                    contentDescription = null,
                                    tint = hsTint,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Offline Hotspot",
                                    color = hsTint,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!hotspotMessage.isNullOrBlank()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (hotspotError) Color(0xFF241416) else SenseiColors.Graphite)
                        .border(
                            1.dp,
                            if (hotspotError) SenseiColors.StatusError.copy(alpha = 0.45f) else SenseiColors.Hairline,
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (hotspotStarting) "⏳ $hotspotMessage" else hotspotMessage,
                        color = if (hotspotError) Color(0xFFFFB4AB) else SenseiColors.Silver,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (hotspotError) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SenseiColors.Titanium)
                                .senseiBounceClick { onOpenWifiSettings() }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "WI-FI",
                                color = SenseiColors.Obsidian,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // File, Media & Installed Apps Picker Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .senseiEntrance(100),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SenseiColors.Titanium)
                        .senseiBounceClick { onPickFiles() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = SenseiColors.Obsidian,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Files",
                        color = SenseiColors.Obsidian,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SenseiColors.Graphite)
                        .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(16.dp))
                        .senseiBounceClick { onPickMedia() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = SenseiColors.Titanium,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Media",
                        color = SenseiColors.Titanium,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SenseiColors.Graphite)
                        .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(16.dp))
                        .senseiBounceClick { onPickApps() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Android,
                        contentDescription = null,
                        tint = SenseiColors.Titanium,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Apps",
                        color = SenseiColors.Titanium,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Queued Files Card
        if (files.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(SenseiColors.Carbon)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(22.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${files.size} READY  •  ${FormatUtils.formatBytes(totalBytes)}",
                            color = SenseiColors.Ash,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            text = "CLEAR",
                            color = SenseiColors.Pewter,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.senseiBounceClick { onClearQueue() }
                        )
                    }

                    files.take(5).forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(SenseiColors.Graphite)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(SenseiColors.Slate)
                                    .border(0.6.dp, Color(0x1EFFFFFF), RoundedCornerShape(11.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                MediaThumbnail(
                                    uriString = item.uriString,
                                    mimeType = item.mimeType,
                                    fileName = item.name
                                ) {
                                    Text(
                                        text = FormatUtils.fileCategoryLabel(item.mimeType, item.name),
                                        color = SenseiColors.Silver,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    color = SenseiColors.Titanium,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = FormatUtils.formatBytes(item.sizeBytes),
                                    color = SenseiColors.Pewter,
                                    fontSize = 11.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(SenseiColors.Charcoal)
                                    .senseiBounceClick { onRemoveFile(item) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove",
                                    tint = SenseiColors.Ash,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    if (files.size > 5) {
                        Text(
                            text = "+${files.size - 5} more files in queue",
                            color = SenseiColors.Pewter,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
            }
        }

        // Animated QR Share Portal Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .senseiEntrance(150)
                    .clip(RoundedCornerShape(28.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(28.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = null,
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (showWifiQr) "WI-FI JOIN QR" else "SENSEI SHARE QR",
                            color = SenseiColors.Silver,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.6.sp
                        )
                    }
                    if (hotspotCreds != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SenseiColors.Slate)
                                .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(50))
                                .senseiBounceClick { showWifiQr = !showWifiQr }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (showWifiQr) "APP QR" else "WI-FI QR",
                                color = SenseiColors.Titanium,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                AnimatedContent(
                    targetState = qrBitmap,
                    transitionSpec = {
                        (fadeIn(tween(260)) + scaleIn(initialScale = 0.90f)) togetherWith fadeOut(tween(180))
                    },
                    label = "qrReveal"
                ) { bmp ->
                    if (bmp != null) {
                        Box(
                            modifier = Modifier
                                .size(252.dp)
                                .padding(2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val c = SenseiColors.Silver.copy(alpha = 0.65f)
                                val sw = 2.dp.toPx()
                                val len = 20.dp.toPx()
                                val m = 1.dp.toPx()
                                // Top-left
                                drawLine(c, Offset(m, m + len), Offset(m, m), sw, StrokeCap.Round)
                                drawLine(c, Offset(m, m), Offset(m + len, m), sw, StrokeCap.Round)
                                // Top-right
                                drawLine(c, Offset(size.width - m - len, m), Offset(size.width - m, m), sw, StrokeCap.Round)
                                drawLine(c, Offset(size.width - m, m), Offset(size.width - m, m + len), sw, StrokeCap.Round)
                                // Bottom-left
                                drawLine(c, Offset(m, size.height - m - len), Offset(m, size.height - m), sw, StrokeCap.Round)
                                drawLine(c, Offset(m, size.height - m), Offset(m + len, size.height - m), sw, StrokeCap.Round)
                                // Bottom-right
                                drawLine(c, Offset(size.width - m - len, size.height - m), Offset(size.width - m, size.height - m), sw, StrokeCap.Round)
                                drawLine(c, Offset(size.width - m, size.height - m - len), Offset(size.width - m, size.height - m), sw, StrokeCap.Round)
                            }
                            Box(
                                modifier = Modifier
                                    .size(226.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color(0xFFF4F4F6))
                                    .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(22.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = if (showWifiQr) "Sensei Share Wi-Fi QR Code" else "Sensei Share Branded QR Code",
                                    filterQuality = FilterQuality.High,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(204.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(SenseiColors.Graphite)
                                .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(24.dp))
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    hotspotStarting -> "Starting offline hotspot…"
                                    activeMode == ShareMode.HOTSPOT -> "Acquiring hotspot IP…"
                                    else -> "Connect both phones to Wi-Fi\nor tap Offline Hotspot"
                                },
                                color = SenseiColors.Ash,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                if (hotspotCreds != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (showWifiQr) {
                            "Scan with phone Camera or Sensei Share to join Wi-Fi"
                        } else {
                            "Scan with Sensei Share (or tap WI-FI QR above for Camera)"
                        },
                        color = SenseiColors.Pewter,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Hotspot Credentials if active
                if (hotspotCreds != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("HOTSPOT", color = SenseiColors.Pewter, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            Text(hotspotCreds.ssid, color = SenseiColors.Titanium, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("KEY", color = SenseiColors.Pewter, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            Text(hotspotCreds.password.ifBlank { "Open" }, color = SenseiColors.Titanium, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // Direct Browser Link Pill (copyable)
                if (sharePayload != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                            .senseiBounceClick {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Sensei Share Link", sharePayload.url))
                                onShowToast("Link copied — open on any browser!")
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "BROWSER LINK & ONE-TAP ZIP",
                                color = SenseiColors.Pewter,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = sharePayload.url,
                                color = SenseiColors.Titanium,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy link",
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Quick-Push Peer Strip
        if (peers.isNotEmpty() && files.isNotEmpty()) {
            item {
                Text(
                    text = "DIRECT PUSH TO PEER",
                    color = SenseiColors.Pewter,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(peers, key = { it.id }) { peer ->
                        Column(
                            modifier = Modifier
                                .width(116.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(SenseiColors.Graphite)
                                .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(20.dp))
                                .senseiBounceClick { onSendToPeer(peer) }
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(SenseiColors.Titanium),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = peer.name.take(1).uppercase(),
                                    color = SenseiColors.Obsidian,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = peer.name,
                                color = SenseiColors.Titanium,
                                fontSize = 12.sp,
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
}
