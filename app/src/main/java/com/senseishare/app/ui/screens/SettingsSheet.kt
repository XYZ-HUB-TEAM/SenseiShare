package com.senseishare.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.BuildConfig
import com.senseishare.app.model.AppSettings
import com.senseishare.app.model.SnowMode
import com.senseishare.app.network.WormholeHealthResult
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.ui.components.LegalTab
import com.senseishare.app.ui.components.SenseiAppIconTile
import com.senseishare.app.ui.components.senseiBounceClick
import kotlinx.coroutines.launch

@Composable
fun SettingsSheet(
    visible: Boolean,
    settings: AppSettings,
    onSave: (AppSettings) -> Unit,
    onTestWormholeServer: suspend (String) -> WormholeHealthResult = {
        WormholeHealthResult(false, false, "Unavailable")
    },
    onShareSelfApp: () -> Unit = {},
    backgroundAllowed: Boolean = false,
    onRequestBackgroundPermission: () -> Unit = {},
    onOpenBatterySettings: () -> Unit = {},
    checkingUpdate: Boolean = false,
    updateStatusText: String? = null,
    onCheckForUpdates: () -> Unit = {},
    onOpenLegal: (LegalTab) -> Unit = {},
    onReplaySplash: () -> Unit,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }, animationSpec = spring(dampingRatio = 0.82f)),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
    ) {
        val scope = rememberCoroutineScope()
        var deviceName by remember(settings.deviceName, visible) { mutableStateOf(settings.deviceName) }
        var wormholeUrl by remember(settings.wormholeServerUrl, visible) { mutableStateOf(settings.wormholeServerUrl) }
        var testingServer by remember(visible) { mutableStateOf(false) }
        var testStatus by remember(visible) { mutableStateOf<Pair<Boolean, String>?>(null) }
        var autoAccept by remember(settings.autoAcceptSameWifi, visible) { mutableStateOf(settings.autoAcceptSameWifi) }
        var haptics by remember(settings.hapticFeedback, visible) { mutableStateOf(settings.hapticFeedback) }
        var appLock by remember(settings.appLockEnabled, visible) { mutableStateOf(settings.appLockEnabled) }
        var snowMode by remember(settings.snowMode, visible) { mutableStateOf(settings.snowMode) }
        var motionBlur by remember(settings.motionBlurEnabled, visible) { mutableStateOf(settings.motionBlurEnabled) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.68f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(16.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(30.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SenseiAppIconTile(size = 54.dp)
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "SENSEI SHARE",
                            color = SenseiColors.Titanium,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}  •  Nearby + Wormhole P2P",
                            color = SenseiColors.Pewter,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Column {
                    Text(
                        text = "DEVICE NAME",
                        color = SenseiColors.Pewter,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.6.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicTextField(
                            value = deviceName,
                            onValueChange = { if (it.length <= 26) deviceName = it },
                            singleLine = true,
                            textStyle = TextStyle(color = SenseiColors.Titanium, fontSize = 14.sp),
                            cursorBrush = SolidColor(SenseiColors.Titanium),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Column {
                    Text(
                        text = "CUSTOM WORMHOLE SERVER (OPTIONAL)",
                        color = SenseiColors.Pewter,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.4.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(SenseiColors.Graphite)
                                .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (wormholeUrl.isEmpty()) {
                                Text(
                                    text = "Leave blank for Zero-Setup Instant P2P",
                                    color = SenseiColors.Smoke,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1
                                )
                            }
                            BasicTextField(
                                value = wormholeUrl,
                                onValueChange = {
                                    wormholeUrl = it
                                    testStatus = null
                                },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = SenseiColors.Titanium,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                ),
                                cursorBrush = SolidColor(SenseiColors.Titanium),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF1E1E26))
                                .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(14.dp))
                                .senseiBounceClick {
                                    if (!testingServer && wormholeUrl.isNotBlank()) {
                                        testingServer = true
                                        testStatus = null
                                        scope.launch {
                                            val res = onTestWormholeServer(wormholeUrl.trim())
                                            testingServer = false
                                            testStatus = res.ok to res.message
                                        }
                                    }
                                }
                                .padding(horizontal = 13.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (testingServer) "•••" else "TEST",
                                color = SenseiColors.Titanium,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (testStatus != null) {
                        Spacer(modifier = Modifier.height(5.dp))
                        val (ok, msg) = testStatus!!
                        Text(
                            text = msg,
                            color = if (ok) SenseiColors.StatusReady else SenseiColors.StatusError,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    } else {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Built-in E2EE signaling works out of the box. Only add a Worker URL if you want custom TURN relay.",
                            color = SenseiColors.Smoke,
                            fontSize = 10.5.sp
                        )
                    }
                }

                ToggleRow(
                    title = "Auto-accept on same Wi-Fi",
                    subtitle = "Skip the incoming prompt from nearby devices",
                    checked = autoAccept,
                    onCheckedChange = { autoAccept = it }
                )

                ToggleRow(
                    title = "Tactile haptic feedback",
                    subtitle = "Subtle vibration on taps, scans & completions",
                    checked = haptics,
                    onCheckedChange = { haptics = it }
                )

                ToggleRow(
                    title = "App Lock (Biometric / PIN)",
                    subtitle = "Optional fingerprint, face, or device PIN lock on open",
                    checked = appLock,
                    onCheckedChange = { appLock = it }
                )

                ToggleRow(
                    title = "Motion Blur transitions",
                    subtitle = "Smooth directional blur when switching tabs (Android 12+)",
                    checked = motionBlur,
                    onCheckedChange = { motionBlur = it }
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "SNOW PARTICLES",
                        color = SenseiColors.Pewter,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.4.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SenseiColors.Graphite)
                            .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(12.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SnowMode.entries.forEach { mode ->
                            val selected = mode == snowMode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) SenseiColors.Titanium else Color.Transparent)
                                    .senseiBounceClick(scaleDown = 0.96f) { snowMode = mode },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (selected) SenseiColors.Obsidian else SenseiColors.Ash,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // Blocked Devices List (#32)
                if (settings.blockedPeerNames.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(SenseiColors.Graphite)
                            .border(0.9.dp, Color(0x44EF4444), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "BLOCKED DEVICES (${settings.blockedPeerNames.size})",
                            color = Color(0xFFFCA5A5),
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )
                        settings.blockedPeerNames.sorted().forEach { peer ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = peer,
                                    color = SenseiColors.Titanium,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF1F1F28))
                                        .border(0.75.dp, SenseiColors.HairlineBright, RoundedCornerShape(8.dp))
                                        .senseiBounceClick {
                                            onSave(settings.copy(blockedPeerNames = settings.blockedPeerNames - peer))
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "UNBLOCK",
                                        color = SenseiColors.Silver,
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SenseiColors.Graphite)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Column {
                        Text(
                            text = "SAVE LOCATION",
                            color = SenseiColors.Pewter,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            text = "Downloads/SenseiShare",
                            color = SenseiColors.Silver,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Background Execution Permission (Battery Unrestricted)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SenseiColors.Graphite)
                        .border(
                            0.9.dp,
                            if (backgroundAllowed) SenseiColors.StatusReady.copy(alpha = 0.45f) else Color(0x55F59E0B),
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "RUN IN BACKGROUND",
                                color = SenseiColors.Pewter,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.4.sp
                            )
                            Text(
                                text = if (backgroundAllowed) "ALLOWED" else "NOT ALLOWED",
                                color = if (backgroundAllowed) SenseiColors.StatusReady else Color(0xFFFBBF24),
                                fontSize = 9.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Allows Sensei Share to stay alive without battery restrictions so Wormhole & big transfers don't cancel when you switch apps.",
                            color = SenseiColors.Silver.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (backgroundAllowed) Color(0xFF1F1F28) else SenseiColors.Titanium)
                                .border(
                                    0.75.dp,
                                    if (backgroundAllowed) SenseiColors.HairlineBright else Color.Transparent,
                                    RoundedCornerShape(11.dp)
                                )
                                .senseiBounceClick {
                                    if (backgroundAllowed) onOpenBatterySettings() else onRequestBackgroundPermission()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (backgroundAllowed) "BATTERY SETTINGS" else "ALLOW BACKGROUND PERMISSION",
                                color = if (backgroundAllowed) SenseiColors.Titanium else SenseiColors.Obsidian,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }
                    }
                }

                // Auto Updater check row
                val hasUpdate = updateStatusText?.contains("available", ignoreCase = true) == true
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SenseiColors.Graphite)
                        .border(
                            0.9.dp,
                            if (hasUpdate) SenseiColors.StatusReady.copy(alpha = 0.50f) else SenseiColors.Hairline,
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "APP UPDATES",
                                color = SenseiColors.Pewter,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.4.sp
                            )
                            Text(
                                text = updateStatusText ?: "Installed: v${BuildConfig.VERSION_NAME}",
                                color = if (hasUpdate) SenseiColors.StatusReady else SenseiColors.Silver,
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (hasUpdate) SenseiColors.StatusReady else Color(0xFF1F1F28))
                                .border(
                                    0.8.dp,
                                    if (hasUpdate) Color.Transparent else SenseiColors.HairlineBright,
                                    RoundedCornerShape(10.dp)
                                )
                                .senseiBounceClick {
                                    if (!checkingUpdate) onCheckForUpdates()
                                }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    checkingUpdate -> "CHECKING…"
                                    hasUpdate -> "VIEW"
                                    else -> "CHECK"
                                },
                                color = if (hasUpdate) SenseiColors.Obsidian else SenseiColors.Titanium,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1A1A22))
                        .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(14.dp))
                        .senseiBounceClick {
                            onDismiss()
                            onShareSelfApp()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "SHARE SENSEI SHARE (.APK)",
                        color = SenseiColors.Titanium,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp
                    )
                }

                // Legal: Terms & Conditions and Privacy Policy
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
                            .border(0.85.dp, SenseiColors.Hairline, RoundedCornerShape(13.dp))
                            .senseiBounceClick { onOpenLegal(LegalTab.TERMS) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "TERMS & CONDITIONS",
                            color = SenseiColors.Silver,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp,
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(SenseiColors.Graphite)
                            .border(0.85.dp, SenseiColors.Hairline, RoundedCornerShape(13.dp))
                            .senseiBounceClick { onOpenLegal(LegalTab.PRIVACY) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "PRIVACY POLICY",
                            color = SenseiColors.Silver,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(SenseiColors.Charcoal)
                            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(16.dp))
                            .senseiBounceClick {
                                onDismiss()
                                onReplaySplash()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "REPLAY SPLASH",
                            color = SenseiColors.Silver,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(SenseiColors.Titanium)
                            .senseiBounceClick {
                                onSave(
                                    settings.copy(
                                        deviceName = deviceName.trim().ifEmpty { settings.deviceName },
                                        autoAcceptSameWifi = autoAccept,
                                        hapticFeedback = haptics,
                                        wormholeServerUrl = wormholeUrl.trim().trimEnd('/'),
                                        appLockEnabled = appLock,
                                        snowMode = snowMode,
                                        motionBlurEnabled = motionBlur
                                    )
                                )
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "SAVE",
                            color = SenseiColors.Obsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = SenseiColors.Titanium, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = SenseiColors.Pewter, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SenseiColors.Obsidian,
                checkedTrackColor = SenseiColors.Titanium,
                uncheckedThumbColor = SenseiColors.Ash,
                uncheckedTrackColor = SenseiColors.Charcoal,
                uncheckedBorderColor = SenseiColors.Hairline
            )
        )
    }
}
