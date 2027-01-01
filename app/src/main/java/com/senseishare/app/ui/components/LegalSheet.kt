package com.senseishare.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.BuildConfig
import com.senseishare.app.theme.SenseiColors

enum class LegalTab(val label: String) {
    TERMS("Terms & Conditions"),
    PRIVACY("Privacy Policy")
}

private data class LegalSection(
    val title: String,
    val body: String
)

private val TERMS_SECTIONS = listOf(
    LegalSection(
        "1. Acceptance of Terms",
        "By installing or using Sensei Share (v${BuildConfig.VERSION_NAME}), you agree to these Terms & Conditions. If you do not agree, please uninstall the app and stop using it."
    ),
    LegalSection(
        "2. How Sensei Share Works",
        "Sensei Share transfers files directly between devices using local Wi-Fi, an offline phone hotspot, or live peer-to-peer WebRTC (Wormhole). Sensei Share does not host a file cloud and never stores your shared files on our servers."
    ),
    LegalSection(
        "3. User Responsibility",
        "You are solely responsible for the files you send, receive, or share via QR codes, links, or 6-digit Wormhole codes. Only share content you own or have permission to distribute, and only accept transfers from people and devices you trust."
    ),
    LegalSection(
        "4. Wormhole & Network Availability",
        "Zero-Setup Wormhole connects devices through direct encrypted WebRTC channels. Connection speed and success depend on your internet quality, carrier NAT/firewall rules, and public signaling availability. Leaving the app without using \"Run in Background\" may cancel an active Wormhole session."
    ),
    LegalSection(
        "5. Verification & File Safety",
        "Transfers include CRC32 checksum checks to detect accidental corruption during delivery. Checksums do not scan files for malware or viruses—always inspect unfamiliar APKs or executables before installing or opening them."
    ),
    LegalSection(
        "6. No Warranty & Limitation of Liability",
        "Sensei Share is provided \"as is\" without warranties of any kind. To the maximum extent permitted by law, the developers are not liable for data loss, failed transfers, carrier data charges, or damages resulting from use of the app."
    ),
    LegalSection(
        "7. Changes to Terms",
        "We may update these terms as new features are released. Continuing to use Sensei Share after an update means you accept the revised Terms & Conditions."
    )
)

private val PRIVACY_SECTIONS = listOf(
    LegalSection(
        "1. Zero Cloud File Storage",
        "Your photos, videos, documents, and APKs are streamed directly from sender to receiver. Sensei Share never uploads, caches, inspects, sells, or stores your file contents on any remote server."
    ),
    LegalSection(
        "2. Local Wi-Fi & Hotspot Mode",
        "In Wi-Fi LAN and Offline Hotspot modes, all discovery beacons, transfer requests, and file bytes remain strictly inside your local network or temporary hotspot. No internet connection is required."
    ),
    LegalSection(
        "3. Wormhole Signaling & Encryption",
        "In Instant Wormhole mode, your device exchanges encrypted WebRTC handshake signals (AES-256-GCM over TLS WebSockets) using a topic hash derived from your 6-digit code via public MQTT brokers (EMQX and HiveMQ) strictly to pair the two devices. Once paired, file data travels directly over encrypted WebRTC (DTLS/SCTP). If you configure a custom Wormhole server URL in Settings, signaling uses that server instead."
    ),
    LegalSection(
        "4. Data Stored On Your Device",
        "Sensei Share keeps only local app data on your phone: your display name, app preferences, a random local device ID, your transfer history list, and received files saved under Downloads/SenseiShare. You can clear transfer history anytime inside the History tab."
    ),
    LegalSection(
        "5. Permissions We Use",
        "• Camera — used only while scanning QR codes.\n• Nearby Wi-Fi / Location — required by Android to discover nearby peers and start an offline hotspot.\n• Notifications — shows live transfer progress and keeps background Wormhole sessions alive when requested.\n• Media / Files — reads only the items you explicitly select to send and saves received files to Downloads/SenseiShare."
    ),
    LegalSection(
        "6. No Tracking or Ads",
        "Sensei Share contains no third-party advertising SDKs, no behavioral tracking, and no account registration."
    ),
    LegalSection(
        "7. Your Choices",
        "You can revoke permissions in Android Settings at any time, clear your history in-app, or remove all local app data by clearing storage or uninstalling Sensei Share."
    )
)

@Composable
fun LegalSheet(
    visible: Boolean,
    initialTab: LegalTab = LegalTab.TERMS,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInVertically(
            initialOffsetY = { it / 2 },
            animationSpec = spring(dampingRatio = 0.84f)
        ),
        exit = fadeOut(tween(160)) + slideOutVertically(targetOffsetY = { it / 2 })
    ) {
        var activeTab by remember(initialTab, visible) { mutableStateOf(initialTab) }
        val scrollState = rememberScrollState()
        val tabs = LegalTab.entries
        val selectedIndex = tabs.indexOf(activeTab).coerceAtLeast(0)
        val slideProgress by animateFloatAsState(
            targetValue = selectedIndex.toFloat(),
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "legalTabSlide"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(horizontal = 16.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.84f)
                    .clip(RoundedCornerShape(30.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(30.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "LEGAL & PRIVACY",
                            color = SenseiColors.Titanium,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp
                        )
                        Text(
                            text = "Sensei Share • Effective Jan 2027",
                            color = SenseiColors.Pewter,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(SenseiColors.Graphite)
                            .border(1.dp, SenseiColors.Hairline, CircleShape)
                            .senseiBounceClick { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close legal dialog",
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Smooth inner-track segmented switcher
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SenseiColors.Graphite)
                        .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                        .padding(4.dp)
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val segW = maxWidth / tabs.size
                        Box(
                            modifier = Modifier
                                .width(segW)
                                .fillMaxHeight()
                                .graphicsLayer { translationX = slideProgress * segW.toPx() }
                                .clip(RoundedCornerShape(10.dp))
                                .background(SenseiColors.Titanium)
                        )
                        Row(modifier = Modifier.fillMaxSize()) {
                            tabs.forEach { tab ->
                                val selected = tab == activeTab
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .senseiBounceClick(scaleDown = 0.96f) { activeTab = tab },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = tab.label,
                                        color = if (selected) SenseiColors.Obsidian else SenseiColors.Ash,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) },
                    modifier = Modifier.weight(1f),
                    label = "legalBody"
                ) { tab ->
                    val sections = if (tab == LegalTab.TERMS) TERMS_SECTIONS else PRIVACY_SECTIONS
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        sections.forEach { section ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(SenseiColors.Graphite)
                                    .border(0.75.dp, SenseiColors.Hairline, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = section.title,
                                    color = SenseiColors.Titanium,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = section.body,
                                    color = SenseiColors.Silver.copy(alpha = 0.88f),
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.5.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SenseiColors.Titanium)
                        .senseiBounceClick { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "I UNDERSTAND",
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
