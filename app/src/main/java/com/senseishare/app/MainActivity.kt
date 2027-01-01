package com.senseishare.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.senseishare.app.data.AppExtractor
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.data.SenseiStore
import com.senseishare.app.model.AppSettings
import com.senseishare.app.model.AppTab
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharedFileItem
import com.senseishare.app.model.TransferHistoryRecord
import com.senseishare.app.network.HybridShareManager
import com.senseishare.app.network.WormholeShareManager
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.theme.SenseiShareTheme
import com.senseishare.app.ui.components.AppPickerSheet
import com.senseishare.app.ui.components.IncomingRequestSheet
import com.senseishare.app.ui.components.SenseiFloatingDock
import com.senseishare.app.ui.components.TransferProgressOverlay
import com.senseishare.app.ui.screens.HistoryScreen
import com.senseishare.app.ui.screens.HomeScreen
import com.senseishare.app.ui.screens.ReceiveScreen
import com.senseishare.app.ui.screens.SendScreen
import com.senseishare.app.ui.screens.SenseiSplashScreen
import com.senseishare.app.ui.screens.SettingsSheet
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private var incomingShareUris by mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        incomingShareUris = extractSharedUris(intent)

        setContent {
            SenseiShareTheme {
                SenseiShareRoot(
                    sharedUrisFromIntent = incomingShareUris,
                    onConsumeIntentUris = { incomingShareUris = emptyList() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val uris = extractSharedUris(intent)
        if (uris.isNotEmpty()) incomingShareUris = uris
    }

    @Suppress("DEPRECATION")
    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list.orEmpty()
            }
            else -> emptyList()
        }
    }
}

@Composable
private fun SenseiShareRoot(
    sharedUrisFromIntent: List<Uri>,
    onConsumeIntentUris: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val store = remember { SenseiStore(context) }

    var showSplash by remember { mutableStateOf(true) }
    var splashExitProgress by remember { mutableFloatStateOf(0f) }
    var selectedTab by remember { mutableStateOf(AppTab.HOME) }
    var showSettings by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var wormholeSelected by remember { mutableStateOf(false) }
    var scannerResetKey by remember { mutableIntStateOf(0) }

    var settings by remember { mutableStateOf(store.loadSettings()) }
    val history = remember { mutableStateListOf<TransferHistoryRecord>().apply { addAll(store.loadHistory()) } }
    val queuedFiles = remember { mutableStateListOf<SharedFileItem>() }

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val deviceId = remember { store.getOrCreateDeviceId() }

    val engine = remember {
        HybridShareManager(
            context = context,
            scope = scope,
            deviceId = deviceId,
            settingsProvider = { settings },
            onHistoryAdded = { record ->
                history.add(0, record)
                store.saveHistory(history.toList())
            }
        )
    }

    val wormhole = remember {
        WormholeShareManager(
            context = context,
            scope = scope,
            deviceId = deviceId,
            settingsProvider = { settings },
            onHistoryAdded = { record ->
                history.add(0, record)
                store.saveHistory(history.toList())
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            engine.release()
            wormhole.release()
        }
    }

    DisposableEffect(lifecycleOwner, showSplash) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !showSplash) {
                engine.refreshNetworkState()
                engine.triggerDiscoveryBurst(queuedFiles.toList())
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val openWifiSettings: () -> Unit = {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_WIFI)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(context, "Open Wi-Fi in Settings", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val requiredHotspotPerms = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    val hotspotPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it } || requiredHotspotPerms.any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            engine.startOfflineHotspot(queuedFiles.toList())
        } else {
            Toast.makeText(context, "Nearby Wi-Fi / Location permission is needed for Offline Hotspot", Toast.LENGTH_LONG).show()
        }
    }

    val startHotspotWithPerms: () -> Unit = {
        val hasPerm = requiredHotspotPerms.any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (hasPerm) {
            engine.startOfflineHotspot(queuedFiles.toList())
        } else {
            hotspotPermLauncher.launch(requiredHotspotPerms)
        }
    }

    val nearbyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        engine.refreshNetworkState()
        engine.startDiscoveryAndServer(queuedFiles.toList())
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
    }

    val docPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                FormatUtils.readFileItem(context, uri)?.let { item ->
                    if (queuedFiles.none { it.uriString == item.uriString }) {
                        queuedFiles.add(item)
                    }
                }
            }
            engine.updateSharedQueue(queuedFiles.toList())
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                FormatUtils.readFileItem(context, uri)?.let { item ->
                    if (queuedFiles.none { it.uriString == item.uriString }) {
                        queuedFiles.add(item)
                    }
                }
            }
            engine.updateSharedQueue(queuedFiles.toList())
        }
    }

    LaunchedEffect(sharedUrisFromIntent) {
        if (sharedUrisFromIntent.isNotEmpty()) {
            sharedUrisFromIntent.forEach { uri ->
                FormatUtils.readFileItem(context, uri)?.let { item ->
                    if (queuedFiles.none { it.uriString == item.uriString }) {
                        queuedFiles.add(item)
                    }
                }
            }
            selectedTab = AppTab.SEND
            engine.startDiscoveryAndServer(queuedFiles.toList())
            onConsumeIntentUris()
        }
    }

    LaunchedEffect(showSplash) {
        if (!showSplash) {
            val perms = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.NEARBY_WIFI_DEVICES)
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            val missing = perms.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isEmpty()) {
                engine.startDiscoveryAndServer(queuedFiles.toList())
            } else {
                nearbyPermLauncher.launch(missing.toTypedArray())
            }
        }
    }

    val peers by engine.peers.collectAsState()
    val isScanning by engine.isScanning.collectAsState()
    val isSubnetProbing by engine.isSubnetProbing.collectAsState()
    val activeMode by engine.activeMode.collectAsState()
    val wifiConnected by engine.wifiConnected.collectAsState()
    val externalHotspot by engine.externalHotspotDetected.collectAsState()
    val localUrl by engine.localUrl.collectAsState()
    val hotspotCreds by engine.hotspotCredentials.collectAsState()
    val hotspotMsg by engine.hotspotStatusMessage.collectAsState()
    val hotspotStarting by engine.hotspotStarting.collectAsState()
    val hotspotError by engine.hotspotError.collectAsState()
    val localTransfer by engine.activeTransfer.collectAsState()
    val localIncomingReq by engine.incomingRequest.collectAsState()
    val localStatusBanner by engine.statusBanner.collectAsState()

    val wormholeState by wormhole.sessionState.collectAsState()
    val wormholeTransfer by wormhole.activeTransfer.collectAsState()
    val wormholeIncomingReq by wormhole.incomingRequest.collectAsState()
    val wormholeBanner by wormhole.statusBanner.collectAsState()

    val activeTransfer = wormholeTransfer ?: localTransfer
    val incomingReq = wormholeIncomingReq ?: localIncomingReq
    val statusBanner = wormholeBanner ?: localStatusBanner
    val displayMode = if (wormholeSelected) ShareMode.WORMHOLE else activeMode

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            delay(3600)
            engine.clearStatusBanner()
            wormhole.clearStatusBanner()
        }
    }

    val queuedTotalBytes = queuedFiles.sumOf { it.sizeBytes }
    val sharePayload = remember(localUrl, hotspotCreds, activeMode, queuedFiles.size, queuedTotalBytes, settings.deviceName) {
        engine.buildCurrentPayload(queuedFiles.toList())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SenseiColors.Obsidian)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val revealP = if (showSplash) splashExitProgress.coerceIn(0f, 1f) else 1f
                    val scale = 0.965f + 0.035f * revealP
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - revealP) * 26f
                    alpha = revealP
                }
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Ultra-snappy crossfade between tabs (zero dual-screen slide jank)
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(tween(150)) togetherWith fadeOut(tween(100))
                },
                label = "tabTransition"
            ) { tab ->
                when (tab) {
                    AppTab.HOME -> HomeScreen(
                        deviceName = settings.deviceName,
                        activeMode = displayMode,
                        wifiConnected = wifiConnected,
                        hotspotActive = hotspotCreds != null || externalHotspot,
                        hotspotMessage = hotspotMsg,
                        hotspotStarting = hotspotStarting,
                        hotspotError = hotspotError,
                        isScanning = isScanning,
                        peers = peers,
                        queuedCount = queuedFiles.size,
                        recentRecord = history.firstOrNull(),
                        onSendClick = {
                            engine.startDiscoveryAndServer(queuedFiles.toList())
                            selectedTab = AppTab.SEND
                        },
                        onReceiveClick = {
                            engine.startDiscoveryAndServer(queuedFiles.toList())
                            selectedTab = AppTab.RECEIVE
                        },
                        onSelectQuickMode = { mode ->
                            when (mode) {
                                ShareMode.HOTSPOT -> {
                                    wormholeSelected = false
                                    wormhole.closeSession(clearOverlay = false)
                                    startHotspotWithPerms()
                                }
                                ShareMode.WORMHOLE -> {
                                    wormholeSelected = true
                                    engine.stopHotspot()
                                    selectedTab = AppTab.SEND
                                }
                                ShareMode.BROWSER -> {
                                    wormholeSelected = false
                                    engine.stopHotspot()
                                    engine.startDiscoveryAndServer(queuedFiles.toList())
                                    selectedTab = AppTab.SEND
                                }
                                ShareMode.WIFI_LAN -> {
                                    wormholeSelected = false
                                    wormhole.closeSession(clearOverlay = false)
                                    engine.stopHotspot()
                                    engine.startDiscoveryAndServer(queuedFiles.toList())
                                }
                            }
                        },
                        onOpenWifiSettings = openWifiSettings,
                        onPeerTap = { peer ->
                            if (queuedFiles.isEmpty()) {
                                selectedTab = AppTab.SEND
                                Toast.makeText(context, "Add files to send to ${peer.name}", Toast.LENGTH_SHORT).show()
                            } else {
                                engine.sendFilesToPeer(peer, queuedFiles.toList())
                            }
                        },
                        onRefreshRadar = {
                            engine.triggerDiscoveryBurst(queuedFiles.toList())
                        },
                        onOpenHistory = { selectedTab = AppTab.HISTORY },
                        onOpenSettings = { showSettings = true }
                    )

                    AppTab.SEND -> SendScreen(
                        files = queuedFiles,
                        peers = peers,
                        sharePayload = sharePayload,
                        activeMode = displayMode,
                        hotspotCreds = hotspotCreds,
                        hotspotMessage = hotspotMsg,
                        hotspotStarting = hotspotStarting,
                        hotspotError = hotspotError,
                        wormholeServerUrl = settings.wormholeServerUrl,
                        wormholeState = wormholeState,
                        onPickFiles = { docPickerLauncher.launch(arrayOf("*/*")) },
                        onPickMedia = {
                            mediaPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        onPickApps = { showAppPicker = true },
                        onRemoveFile = { item ->
                            queuedFiles.remove(item)
                            engine.updateSharedQueue(queuedFiles.toList())
                        },
                        onClearQueue = {
                            queuedFiles.clear()
                            engine.updateSharedQueue(emptyList())
                            wormhole.closeSession(clearOverlay = false)
                        },
                        onSelectMode = { mode ->
                            when (mode) {
                                ShareMode.HOTSPOT -> {
                                    wormholeSelected = false
                                    wormhole.closeSession(clearOverlay = false)
                                    startHotspotWithPerms()
                                }
                                ShareMode.WORMHOLE -> {
                                    wormholeSelected = true
                                    engine.stopHotspot()
                                }
                                else -> {
                                    wormholeSelected = false
                                    wormhole.closeSession(clearOverlay = false)
                                    engine.stopHotspot()
                                    engine.startDiscoveryAndServer(queuedFiles.toList())
                                }
                            }
                        },
                        onSaveWormholeServer = { url ->
                            val updated = settings.copy(wormholeServerUrl = url)
                            settings = updated
                            store.saveSettings(updated)
                            wormhole.clearSessionError()
                        },
                        onTestWormholeServer = { url -> wormhole.testServer(url) },
                        onStartWormhole = { wormhole.startSending(queuedFiles.toList()) },
                        onCloseWormhole = { wormhole.closeSession(clearOverlay = true) },
                        onOpenWifiSettings = openWifiSettings,
                        onSendToPeer = { peer ->
                            engine.sendFilesToPeer(peer, queuedFiles.toList())
                        },
                        onShowToast = { msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    )

                    AppTab.RECEIVE -> ReceiveScreen(
                        deviceName = settings.deviceName,
                        cameraPermissionGranted = cameraGranted,
                        peers = peers,
                        wifiConnected = wifiConnected,
                        hotspotActive = hotspotCreds != null || externalHotspot,
                        isSubnetProbing = isSubnetProbing,
                        scanPaused = activeTransfer != null,
                        scannerResetKey = scannerResetKey,
                        wormholeServerUrl = settings.wormholeServerUrl,
                        onRequestCameraPermission = {
                            cameraPermLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onPayloadScanned = { payload ->
                            if (payload.mode == ShareMode.WORMHOLE && !payload.wormholeCode.isNullOrBlank()) {
                                wormhole.joinAndReceive(
                                    com.senseishare.app.network.WormholeTarget(
                                        serverUrl = payload.wormholeServer,
                                        code = payload.wormholeCode
                                    )
                                )
                            } else {
                                engine.connectAndReceiveFromPayload(payload)
                            }
                        },
                        onWifiQrScanned = { creds ->
                            engine.connectFromWifiQr(creds)
                        },
                        onWormholeJoin = { target ->
                            wormhole.joinAndReceive(target)
                        },
                        onPeerTap = { peer ->
                            if (queuedFiles.isEmpty()) {
                                selectedTab = AppTab.SEND
                                Toast.makeText(context, "Add files to send to ${peer.name}", Toast.LENGTH_SHORT).show()
                            } else {
                                engine.sendFilesToPeer(peer, queuedFiles.toList())
                            }
                        },
                        onRefreshRadar = {
                            engine.triggerDiscoveryBurst(queuedFiles.toList())
                        },
                        onOpenWifiSettings = openWifiSettings,
                        onShowMessage = { msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    )

                    AppTab.HISTORY -> HistoryScreen(
                        records = history,
                        onOpenRecord = { rec ->
                            val uriStr = rec.localUriString
                            if (uriStr != null) {
                                try {
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(Uri.parse(uriStr), rec.mimeType.ifBlank { "*/*" })
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(viewIntent)
                                } catch (_: Exception) {
                                    Toast.makeText(context, "No app available to open ${rec.fileName}", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                Toast.makeText(context, "File unavailable", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onResendRecord = { rec ->
                            val uriStr = rec.localUriString
                            if (uriStr != null) {
                                val item = SharedFileItem(
                                    uriString = uriStr,
                                    name = rec.fileName,
                                    sizeBytes = rec.sizeBytes,
                                    mimeType = rec.mimeType
                                )
                                if (queuedFiles.none { it.uriString == item.uriString }) {
                                    queuedFiles.add(item)
                                }
                                engine.startDiscoveryAndServer(queuedFiles.toList())
                                selectedTab = AppTab.SEND
                            } else {
                                Toast.makeText(context, "Original file unavailable", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onDeleteRecord = { rec ->
                            history.remove(rec)
                            store.saveHistory(history.toList())
                        },
                        onClearHistory = {
                            history.clear()
                            store.saveHistory(emptyList())
                        },
                        onSendClick = {
                            engine.startDiscoveryAndServer(queuedFiles.toList())
                            selectedTab = AppTab.SEND
                        },
                        onReceiveClick = {
                            engine.startDiscoveryAndServer(queuedFiles.toList())
                            selectedTab = AppTab.RECEIVE
                        }
                    )
                }
            }

            // Floating Glass Dock Navigation
            SenseiFloatingDock(
                selectedTab = selectedTab,
                queuedCount = queuedFiles.size,
                onSelect = { tab ->
                    selectedTab = tab
                    if (tab == AppTab.SEND || tab == AppTab.RECEIVE) {
                        engine.startDiscoveryAndServer(queuedFiles.toList())
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
            )

            // Transient status toast capsule
            AnimatedVisibility(
                visible = !statusBanner.isNullOrBlank(),
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp, start = 24.dp, end = 24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SenseiColors.Graphite)
                        .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(50))
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        color = SenseiColors.Titanium,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Modals & Overlays (IncomingRequestSheet MUST render above TransferProgressOverlay so Accept/Decline is never hidden behind WAIT!)
        if (!showSplash) {
            TransferProgressOverlay(
                progress = if (incomingReq != null) null else activeTransfer,
                onCancel = {
                    if (wormholeTransfer != null) {
                        wormhole.cancelActiveTransfer()
                    } else {
                        engine.cancelActiveTransfer()
                    }
                    scannerResetKey++
                },
                onDismiss = {
                    if (wormholeTransfer != null) {
                        wormhole.dismissTransferOverlay()
                    } else {
                        engine.dismissTransferOverlay()
                    }
                    scannerResetKey++
                },
                onOpenWifiSettings = openWifiSettings
            )

            IncomingRequestSheet(
                request = incomingReq,
                onAccept = {
                    if (wormholeIncomingReq != null) {
                        wormhole.respondToIncomingRequest(true)
                    } else {
                        engine.respondToIncomingRequest(true)
                    }
                },
                onDecline = {
                    if (wormholeIncomingReq != null) {
                        wormhole.respondToIncomingRequest(false)
                    } else {
                        engine.respondToIncomingRequest(false)
                    }
                }
            )

            SettingsSheet(
                visible = showSettings,
                settings = settings,
                onSave = { updated: AppSettings ->
                    settings = updated
                    store.saveSettings(updated)
                    wormhole.clearSessionError()
                },
                onTestWormholeServer = { url -> wormhole.testServer(url) },
                onShareSelfApp = {
                    val selfApk = AppExtractor.getSelfApkItem(context)
                    if (selfApk != null) {
                        if (queuedFiles.none { it.uriString == selfApk.uriString }) {
                            queuedFiles.add(0, selfApk)
                        }
                        engine.startDiscoveryAndServer(queuedFiles.toList())
                        selectedTab = AppTab.SEND
                        Toast.makeText(context, "Sensei Share APK ready to send!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Could not locate app APK", Toast.LENGTH_SHORT).show()
                    }
                },
                onReplaySplash = {
                    splashExitProgress = 0f
                    showSplash = true
                },
                onDismiss = { showSettings = false }
            )

            AppPickerSheet(
                visible = showAppPicker,
                onAddApps = { apps ->
                    var added = 0
                    apps.forEach { item ->
                        if (queuedFiles.none { it.uriString == item.uriString }) {
                            queuedFiles.add(item)
                            added++
                        }
                    }
                    if (added > 0) {
                        engine.updateSharedQueue(queuedFiles.toList())
                        Toast.makeText(context, "Added $added app${if (added == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { showAppPicker = false }
            )
        }

        // 3D Portal Splash Layer sits on top and blasts open to reveal the synchronized Main Page underneath
        if (showSplash) {
            SenseiSplashScreen(
                onExitProgress = { p -> splashExitProgress = p },
                onFinished = { showSplash = false }
            )
        }
    }
}
