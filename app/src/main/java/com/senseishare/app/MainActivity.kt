package com.senseishare.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.senseishare.app.model.TransferStatus
import androidx.core.content.FileProvider
import com.senseishare.app.network.AppUpdater
import com.senseishare.app.network.BackgroundPermissionHelper
import com.senseishare.app.network.BiometricLockHelper
import com.senseishare.app.network.HybridShareManager
import com.senseishare.app.network.InstallLaunchResult
import com.senseishare.app.network.UpdateCheckResult
import com.senseishare.app.network.UpdateReleaseInfo
import com.senseishare.app.network.WormholeSessionState
import com.senseishare.app.network.WormholeShareManager
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.theme.SenseiShareTheme
import com.senseishare.app.ui.components.AppLockOverlay
import com.senseishare.app.ui.components.AppPickerSheet
import com.senseishare.app.ui.components.FilePreviewDialog
import com.senseishare.app.ui.components.FloatingTransferBubble
import com.senseishare.app.ui.components.IncomingRequestSheet
import com.senseishare.app.ui.components.LegalSheet
import com.senseishare.app.ui.components.LegalTab
import com.senseishare.app.ui.components.PreviewTarget
import com.senseishare.app.ui.components.SenseiFloatingDock
import com.senseishare.app.ui.components.SnowParticlesBackground
import com.senseishare.app.ui.components.TransferProgressOverlay
import com.senseishare.app.ui.components.UpdateDialog
import com.senseishare.app.ui.components.UpdateDialogState
import com.senseishare.app.ui.components.senseiBounceClick
import com.senseishare.app.ui.screens.HistoryScreen
import com.senseishare.app.ui.screens.HomeScreen
import com.senseishare.app.ui.screens.ReceiveScreen
import com.senseishare.app.ui.screens.SendScreen
import com.senseishare.app.ui.screens.SenseiSplashScreen
import com.senseishare.app.ui.screens.SettingsSheet
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    var legalTabToShow by remember { mutableStateOf<LegalTab?>(null) }
    var showWormholeBackDialog by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var wormholeSelected by remember { mutableStateOf(false) }
    var scannerResetKey by remember { mutableIntStateOf(0) }

    // Auto-updater state
    var updateInfo by remember { mutableStateOf<UpdateReleaseInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateDialogState by remember { mutableStateOf<UpdateDialogState>(UpdateDialogState.Idle) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateStatusText by remember { mutableStateOf<String?>(null) }
    var updateDownloadJob by remember { mutableStateOf<Job?>(null) }
    var autoUpdateChecked by remember { mutableStateOf(false) }

    // v2.0.0 UI state: Quick Preview, Floating Transfer Bubble & Optional App Lock
    var previewTarget by remember { mutableStateOf<PreviewTarget?>(null) }
    var transferMinimized by remember { mutableStateOf(false) }

    var settings by remember { mutableStateOf(store.loadSettings()) }
    var appLocked by remember { mutableStateOf(settings.appLockEnabled) }
    var appLockError by remember { mutableStateOf<String?>(null) }
    var leftAppToLock by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<TransferHistoryRecord>().apply { addAll(store.loadHistory()) } }
    val queuedFiles = remember { mutableStateListOf<SharedFileItem>() }

    val triggerUnlock: () -> Unit = {
        appLockError = null
        BiometricLockHelper.authenticate(context) { ok, err ->
            if (ok) {
                appLocked = false
                appLockError = null
            } else {
                appLockError = err
            }
        }
    }

    val toggleTrustedPeer: (String) -> Unit = { peerName ->
        val clean = peerName.trim()
        if (clean.isNotEmpty()) {
            val existing = settings.trustedPeerNames.firstOrNull { it.equals(clean, ignoreCase = true) }
            val updatedSet = if (existing != null) {
                settings.trustedPeerNames - existing
            } else {
                settings.trustedPeerNames + clean
            }
            val updated = settings.copy(trustedPeerNames = updatedSet)
            settings = updated
            store.saveSettings(updated)
            Toast.makeText(
                context,
                if (existing != null) "Removed $clean from Trusted" else "★ $clean added to Trusted (auto-accept on)",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    var showWhatsNewBanner by remember {
        val lastSeen = store.getLastSeenVersionCode()
        val upgraded = lastSeen in 1 until BuildConfig.VERSION_CODE
        if (lastSeen != BuildConfig.VERSION_CODE) {
            store.setLastSeenVersionCode(BuildConfig.VERSION_CODE)
        }
        mutableStateOf(upgraded)
    }

    val blockPeer: (String) -> Unit = { peerName ->
        val clean = peerName.trim()
        if (clean.isNotEmpty()) {
            val updated = settings.copy(
                blockedPeerNames = settings.blockedPeerNames + clean,
                trustedPeerNames = settings.trustedPeerNames.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
            )
            settings = updated
            store.saveSettings(updated)
            Toast.makeText(context, "Blocked $clean — manage in Settings", Toast.LENGTH_SHORT).show()
        }
    }

    val exportHistoryCsv: (List<TransferHistoryRecord>) -> Unit = { items ->
        if (items.isEmpty()) {
            Toast.makeText(context, "No history records to export", Toast.LENGTH_SHORT).show()
        } else {
            try {
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                val csvFile = File(dir, "SenseiShare_History.csv")
                val esc: (String) -> String = { s -> "\"${s.replace("\"", "\"\"")}\"" }
                val sb = StringBuilder("File Name,Size Bytes,MIME Type,Peer,Direction,Mode,Status,Timestamp\n")
                items.forEach { r ->
                    sb.append(esc(r.fileName)).append(',')
                        .append(r.sizeBytes).append(',')
                        .append(esc(r.mimeType)).append(',')
                        .append(esc(r.peerName)).append(',')
                        .append(r.direction.name).append(',')
                        .append(r.mode.name).append(',')
                        .append(r.status.name).append(',')
                        .append(r.timestampMs).append('\n')
                }
                csvFile.writeText(sb.toString(), Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Sensei Share Transfer History")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Export Transfer History CSV"))
            } catch (e: Exception) {
                Toast.makeText(context, "Export failed: ${e.message ?: "error"}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val batchShareHistory: (List<TransferHistoryRecord>) -> Unit = { items ->
        val uris = ArrayList(items.mapNotNull { it.localUriString }.mapNotNull {
            try { Uri.parse(it) } catch (_: Exception) { null }
        })
        if (uris.isEmpty()) {
            Toast.makeText(context, "Selected files are no longer available", Toast.LENGTH_SHORT).show()
        } else {
            try {
                val intent = if (uris.size == 1) {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "*/*"
                        putExtra(Intent.EXTRA_STREAM, uris.first())
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "*/*"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                context.startActivity(Intent.createChooser(intent, "Share ${uris.size} file${if (uris.size == 1) "" else "s"}"))
            } catch (_: Exception) {
                Toast.makeText(context, "No app available to share files", Toast.LENGTH_SHORT).show()
            }
        }
    }

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var backgroundAllowed by remember {
        mutableStateOf(BackgroundPermissionHelper.isIgnoringBatteryOptimizations(context))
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

    DisposableEffect(lifecycleOwner, showSplash, settings.appLockEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && settings.appLockEnabled && !showSplash) {
                leftAppToLock = true
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                backgroundAllowed = BackgroundPermissionHelper.isIgnoringBatteryOptimizations(context)
                if (leftAppToLock && settings.appLockEnabled) {
                    leftAppToLock = false
                    appLocked = true
                }
                if (updateDialogState is UpdateDialogState.NeedsInstallPermission &&
                    downloadedApkFile?.exists() == true &&
                    AppUpdater.canRequestPackageInstalls(context)
                ) {
                    updateDialogState = UpdateDialogState.ReadyToInstall
                }
                if (!showSplash) {
                    engine.refreshNetworkState()
                    engine.triggerDiscoveryBurst(queuedFiles.toList())
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(showSplash, appLocked) {
        if (!showSplash && appLocked && settings.appLockEnabled) {
            triggerUnlock()
        }
    }

    val runUpdateCheck: (Boolean) -> Unit = { manual ->
        if (!checkingUpdate) {
            checkingUpdate = true
            if (manual) updateStatusText = "Checking GitHub Releases…"
            scope.launch {
                val res = AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
                checkingUpdate = false
                store.setLastUpdateCheckMs(System.currentTimeMillis())
                when (res) {
                    is UpdateCheckResult.Available -> {
                        updateInfo = res.info
                        updateStatusText = "Update available: v${res.info.versionName}"
                        val skipped = store.getSkippedUpdateTag()
                        if (manual || skipped != res.info.tagName) {
                            showSettings = false
                            updateDialogState = UpdateDialogState.Idle
                            downloadedApkFile = null
                            showUpdateDialog = true
                        }
                    }
                    is UpdateCheckResult.UpToDate -> {
                        updateStatusText = "Up to date (v${res.currentVersion})"
                        if (manual) {
                            Toast.makeText(context, "You're on the latest version (v${res.currentVersion})", Toast.LENGTH_SHORT).show()
                        }
                    }
                    is UpdateCheckResult.Error -> {
                        updateStatusText = "Installed: v${BuildConfig.VERSION_NAME}"
                        if (manual) {
                            Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    val startUpdateDownload: () -> Unit = {
        val info = updateInfo
        if (info != null) {
            updateDownloadJob?.cancel()
            updateDialogState = UpdateDialogState.Downloading(0L, info.expectedSizeBytes, 0L)
            updateDownloadJob = scope.launch {
                try {
                    val file = AppUpdater.downloadApk(context, info) { dl, total, speed ->
                        updateDialogState = UpdateDialogState.Downloading(dl, total, speed)
                    }
                    downloadedApkFile = file
                    val launchRes = AppUpdater.installApk(context, file)
                    updateDialogState = when (launchRes) {
                        InstallLaunchResult.LAUNCHED -> UpdateDialogState.ReadyToInstall
                        InstallLaunchResult.NEEDS_PERMISSION -> UpdateDialogState.NeedsInstallPermission
                        InstallLaunchResult.FAILED -> UpdateDialogState.Failed("Could not launch Android installer")
                    }
                } catch (e: CancellationException) {
                    updateDialogState = UpdateDialogState.Idle
                } catch (e: Exception) {
                    updateDialogState = UpdateDialogState.Failed(e.message ?: "Download failed — check your connection")
                }
            }
        }
    }

    LaunchedEffect(showSplash) {
        if (!showSplash && !autoUpdateChecked) {
            autoUpdateChecked = true
            delay(1800L)
            val elapsed = System.currentTimeMillis() - store.getLastUpdateCheckMs()
            // Gentle auto-check at most once every 2 hours (manual CHECK in Settings always works immediately)
            if (elapsed > 2 * 60 * 60 * 1000L) {
                runUpdateCheck(false)
            }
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
    val visiblePeers = remember(peers, settings.blockedPeerNames) {
        if (settings.blockedPeerNames.isEmpty()) peers
        else peers.filterNot { p -> settings.blockedPeerNames.any { b -> b.equals(p.name, ignoreCase = true) } }
    }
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
    val wormholeRunning = wormholeState is WormholeSessionState.Waiting ||
        wormholeTransfer?.status == TransferStatus.CONNECTING ||
        wormholeTransfer?.status == TransferStatus.ACTIVE

    val requestBackgroundPermission: () -> Unit = {
        val granted = BackgroundPermissionHelper.isIgnoringBatteryOptimizations(context)
        backgroundAllowed = granted
        if (!granted) {
            Toast.makeText(
                context,
                "Allow Sensei Share to run in background (no battery restrictions)",
                Toast.LENGTH_LONG
            ).show()
            BackgroundPermissionHelper.requestIgnoreBatteryOptimizations(context)
        } else {
            Toast.makeText(context, "Background permission is already enabled", Toast.LENGTH_SHORT).show()
        }
    }

    val runWormholeInBackground: () -> Unit = {
        wormhole.keepAliveInBackground()
        val granted = BackgroundPermissionHelper.isIgnoringBatteryOptimizations(context)
        backgroundAllowed = granted
        showWormholeBackDialog = false
        if (!granted) {
            Toast.makeText(
                context,
                "Tap Allow so Sensei Share can keep running in the background",
                Toast.LENGTH_LONG
            ).show()
            BackgroundPermissionHelper.requestIgnoreBatteryOptimizations(context)
        } else {
            Toast.makeText(context, "Wormhole running in background", Toast.LENGTH_SHORT).show()
            (context as? Activity)?.moveTaskToBack(true)
        }
    }

    val openTransferRecord: (TransferHistoryRecord) -> Unit = { rec ->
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
    }

    BackHandler(enabled = !showSplash && appLocked && settings.appLockEnabled) {
        (context as? Activity)?.moveTaskToBack(true)
    }
    BackHandler(enabled = !showSplash && !appLocked && previewTarget != null) {
        previewTarget = null
    }
    BackHandler(enabled = !showSplash && previewTarget == null && showUpdateDialog && updateDialogState !is UpdateDialogState.Downloading) {
        showUpdateDialog = false
    }
    BackHandler(enabled = !showSplash && previewTarget == null && !showUpdateDialog && legalTabToShow != null) {
        legalTabToShow = null
    }
    BackHandler(enabled = !showSplash && previewTarget == null && !showUpdateDialog && legalTabToShow == null && showSettings) {
        showSettings = false
    }
    BackHandler(enabled = !showSplash && previewTarget == null && !showUpdateDialog && legalTabToShow == null && !showSettings && showWormholeBackDialog) {
        showWormholeBackDialog = false
    }
    BackHandler(enabled = !showSplash && previewTarget == null && !showUpdateDialog && legalTabToShow == null && !showSettings && !showWormholeBackDialog && wormholeRunning) {
        showWormholeBackDialog = true
    }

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

    val anyModalOpen = !showSplash && (showSettings || legalTabToShow != null || showUpdateDialog || showWormholeBackDialog || showAppPicker || previewTarget != null)
    val modalBackdropBlur by animateDpAsState(
        targetValue = if (anyModalOpen && settings.motionBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 8.dp else 0.dp,
        animationSpec = tween(durationMillis = 220, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
        label = "modalBackdropBlur"
    )

    LaunchedEffect(activeTransfer == null) {
        if (activeTransfer == null) transferMinimized = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF101015), SenseiColors.Obsidian, Color(0xFF070709))
                )
            )
    ) {
        // Persistent parallax white snow drifting behind all tabs & swooshing when switching tabs
        if (!showSplash && settings.snowMode.flakeCount > 0) {
            SnowParticlesBackground(
                tabIndex = selectedTab.ordinal,
                flakeCount = settings.snowMode.flakeCount,
                modifier = Modifier.fillMaxSize()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (modalBackdropBlur > 0.1.dp) {
                        Modifier.blur(modalBackdropBlur, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                    } else {
                        Modifier
                    }
                )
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
            // Directional swoosh + GPU motion blur (Android 12+) & velocity scale smear (all Android versions)
            val motionCurve = remember { CubicBezierEasing(0.20f, 0.95f, 0.28f, 1f) }
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enter = slideInHorizontally(
                        animationSpec = tween(durationMillis = 270, easing = motionCurve),
                        initialOffsetX = { fullWidth -> if (forward) (fullWidth * 0.22f).toInt() else -(fullWidth * 0.22f).toInt() }
                    ) + fadeIn(
                        animationSpec = tween(durationMillis = 220, easing = motionCurve)
                    ) + scaleIn(
                        initialScale = 0.965f,
                        animationSpec = tween(durationMillis = 270, easing = motionCurve)
                    )
                    val exit = slideOutHorizontally(
                        animationSpec = tween(durationMillis = 210, easing = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)),
                        targetOffsetX = { fullWidth -> if (forward) -(fullWidth * 0.16f).toInt() else (fullWidth * 0.16f).toInt() }
                    ) + fadeOut(
                        animationSpec = tween(durationMillis = 170)
                    ) + scaleOut(
                        targetScale = 0.97f,
                        animationSpec = tween(durationMillis = 200)
                    )
                    enter togetherWith exit
                },
                label = "tabTransition"
            ) { tab ->
                val tabBlurRadius by transition.animateDp(
                    transitionSpec = { tween(durationMillis = 240, easing = motionCurve) },
                    label = "tabMotionBlur"
                ) { state ->
                    when (state) {
                        EnterExitState.Visible -> 0.dp
                        EnterExitState.PreEnter -> 12.dp
                        EnterExitState.PostExit -> 9.dp
                    }
                }
                val tabVelocityStretchX by transition.animateFloat(
                    transitionSpec = { tween(durationMillis = 240, easing = motionCurve) },
                    label = "tabVelocityStretch"
                ) { state ->
                    when (state) {
                        EnterExitState.Visible -> 1f
                        EnterExitState.PreEnter -> 1.032f
                        EnterExitState.PostExit -> 1.022f
                    }
                }
                val useBlur = settings.motionBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && tabBlurRadius > 0.25.dp
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = tabVelocityStretchX
                        }
                        .then(
                            if (useBlur) {
                                Modifier.blur(tabBlurRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                            } else {
                                Modifier
                            }
                        )
                ) {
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
                        peers = visiblePeers,
                        trustedPeerNames = settings.trustedPeerNames,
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
                        onToggleTrustedPeer = toggleTrustedPeer,
                        onRefreshRadar = {
                            engine.triggerDiscoveryBurst(queuedFiles.toList())
                        },
                        onOpenHistory = { selectedTab = AppTab.HISTORY },
                        onOpenSettings = { showSettings = true }
                    )

                    AppTab.SEND -> SendScreen(
                        files = queuedFiles,
                        peers = visiblePeers,
                        sharePayload = sharePayload,
                        activeMode = displayMode,
                        hotspotCreds = hotspotCreds,
                        hotspotMessage = hotspotMsg,
                        hotspotStarting = hotspotStarting,
                        hotspotError = hotspotError,
                        wormholeServerUrl = settings.wormholeServerUrl,
                        wormholeState = wormholeState,
                        trustedPeerNames = settings.trustedPeerNames,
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
                        onReorderFile = { fromIdx, toIdx ->
                            if (fromIdx in queuedFiles.indices && toIdx in queuedFiles.indices && fromIdx != toIdx) {
                                val moved = queuedFiles.removeAt(fromIdx)
                                queuedFiles.add(toIdx, moved)
                                engine.updateSharedQueue(queuedFiles.toList())
                            }
                        },
                        onPreviewFile = { item ->
                            previewTarget = PreviewTarget(
                                name = item.name,
                                sizeBytes = item.sizeBytes,
                                mimeType = item.mimeType,
                                uriString = item.uriString,
                                subtitle = "Queued"
                            )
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
                        backgroundAllowed = backgroundAllowed,
                        onRunWormholeBackground = runWormholeInBackground,
                        onOpenWifiSettings = openWifiSettings,
                        onSendToPeer = { peer ->
                            engine.sendFilesToPeer(peer, queuedFiles.toList())
                        },
                        onToggleTrustedPeer = toggleTrustedPeer,
                        onShowToast = { msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    )

                    AppTab.RECEIVE -> ReceiveScreen(
                        deviceName = settings.deviceName,
                        cameraPermissionGranted = cameraGranted,
                        peers = visiblePeers,
                        wifiConnected = wifiConnected,
                        hotspotActive = hotspotCreds != null || externalHotspot,
                        isSubnetProbing = isSubnetProbing,
                        scanPaused = activeTransfer != null,
                        scannerResetKey = scannerResetKey,
                        wormholeServerUrl = settings.wormholeServerUrl,
                        trustedPeerNames = settings.trustedPeerNames,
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
                        onToggleTrustedPeer = toggleTrustedPeer,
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
                        onOpenRecord = openTransferRecord,
                        onPreviewRecord = { rec ->
                            previewTarget = PreviewTarget(
                                name = rec.fileName,
                                sizeBytes = rec.sizeBytes,
                                mimeType = rec.mimeType,
                                uriString = rec.localUriString,
                                subtitle = rec.peerName
                            )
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
                        onBatchResend = { items ->
                            var added = 0
                            items.forEach { rec ->
                                val uriStr = rec.localUriString ?: return@forEach
                                if (queuedFiles.none { it.uriString == uriStr }) {
                                    queuedFiles.add(
                                        SharedFileItem(
                                            uriString = uriStr,
                                            name = rec.fileName,
                                            sizeBytes = rec.sizeBytes,
                                            mimeType = rec.mimeType
                                        )
                                    )
                                    added++
                                }
                            }
                            if (added > 0) {
                                engine.startDiscoveryAndServer(queuedFiles.toList())
                                selectedTab = AppTab.SEND
                                Toast.makeText(context, "Queued $added file${if (added == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Selected files unavailable to resend", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onBatchShare = batchShareHistory,
                        onBatchDelete = { items ->
                            val ids = items.map { it.id }.toSet()
                            history.removeAll { it.id in ids }
                            store.saveHistory(history.toList())
                            Toast.makeText(context, "Removed ${items.size} item${if (items.size == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
                        },
                        onExportCsv = exportHistoryCsv,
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
            }

            // Floating Transfer Progress Bubble when minimized (#38)
            FloatingTransferBubble(
                progress = activeTransfer,
                visible = transferMinimized && activeTransfer != null && incomingReq == null,
                onExpand = { transferMinimized = false },
                onDismissOrCancel = {
                    val isDone = activeTransfer?.let {
                        it.status != TransferStatus.ACTIVE && it.status != TransferStatus.CONNECTING
                    } ?: true
                    transferMinimized = false
                    if (isDone) {
                        if (wormholeTransfer != null) wormhole.dismissTransferOverlay() else engine.dismissTransferOverlay()
                    } else {
                        if (wormholeTransfer != null) wormhole.cancelActiveTransfer() else engine.cancelActiveTransfer()
                    }
                    scannerResetKey++
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 86.dp)
            )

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

            // One-time post-upgrade banner (#26)
            AnimatedVisibility(
                visible = !showSplash && !appLocked && showWhatsNewBanner && statusBanner.isNullOrBlank(),
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp, start = 20.dp, end = 20.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF141B17))
                        .border(1.dp, SenseiColors.StatusReady.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .padding(start = 16.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Updated to v${BuildConfig.VERSION_NAME}!",
                        color = SenseiColors.StatusReady,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SenseiColors.StatusReady)
                            .senseiBounceClick { showWhatsNewBanner = false }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "NICE",
                            color = SenseiColors.Obsidian,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Modals & Overlays (IncomingRequestSheet MUST render above TransferProgressOverlay so Accept/Decline is never hidden behind WAIT!)
        if (!showSplash) {
            TransferProgressOverlay(
                progress = if (incomingReq != null || transferMinimized) null else activeTransfer,
                onCancel = {
                    transferMinimized = false
                    if (wormholeTransfer != null) {
                        wormhole.cancelActiveTransfer()
                    } else {
                        engine.cancelActiveTransfer()
                    }
                    scannerResetKey++
                },
                onDismiss = {
                    transferMinimized = false
                    if (wormholeTransfer != null) {
                        wormhole.dismissTransferOverlay()
                    } else {
                        engine.dismissTransferOverlay()
                    }
                    scannerResetKey++
                },
                onOpenWifiSettings = openWifiSettings,
                onOpenFile = openTransferRecord,
                onViewHistory = {
                    transferMinimized = false
                    if (wormholeTransfer != null) {
                        wormhole.dismissTransferOverlay()
                    } else {
                        engine.dismissTransferOverlay()
                    }
                    selectedTab = AppTab.HISTORY
                    scannerResetKey++
                },
                backgroundAllowed = backgroundAllowed,
                onRunInBackground = if (wormholeTransfer != null) runWormholeInBackground else null,
                onMinimize = { transferMinimized = true }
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
                },
                onBlock = { sender ->
                    blockPeer(sender)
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
                    val validated = if (updated.appLockEnabled && !BiometricLockHelper.isDeviceLockAvailable(context)) {
                        Toast.makeText(
                            context,
                            "Set a screen lock (PIN, pattern, or fingerprint) in Android Settings first",
                            Toast.LENGTH_LONG
                        ).show()
                        updated.copy(appLockEnabled = false)
                    } else {
                        updated
                    }
                    if (!validated.appLockEnabled) {
                        appLocked = false
                        appLockError = null
                        leftAppToLock = false
                    } else if (!settings.appLockEnabled && validated.appLockEnabled) {
                        // Keep the user unlocked during this session; lock on next launch or background return
                        appLocked = false
                        appLockError = null
                        leftAppToLock = false
                    }
                    settings = validated
                    store.saveSettings(validated)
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
                backgroundAllowed = backgroundAllowed,
                onRequestBackgroundPermission = requestBackgroundPermission,
                onOpenBatterySettings = { BackgroundPermissionHelper.openBatterySettings(context) },
                checkingUpdate = checkingUpdate,
                updateStatusText = updateStatusText,
                onCheckForUpdates = { runUpdateCheck(true) },
                onOpenLegal = { tab -> legalTabToShow = tab },
                onReplaySplash = {
                    splashExitProgress = 0f
                    showSplash = true
                },
                onDismiss = { showSettings = false }
            )

            LegalSheet(
                visible = legalTabToShow != null,
                initialTab = legalTabToShow ?: LegalTab.TERMS,
                onDismiss = { legalTabToShow = null }
            )

            UpdateDialog(
                visible = showUpdateDialog,
                currentVersion = BuildConfig.VERSION_NAME,
                releaseInfo = updateInfo,
                state = updateDialogState,
                onStartDownload = startUpdateDownload,
                onCancelDownload = {
                    updateDownloadJob?.cancel()
                    updateDownloadJob = null
                    updateDialogState = UpdateDialogState.Idle
                },
                onInstallNow = {
                    val file = downloadedApkFile
                    if (file != null && file.exists()) {
                        val res = AppUpdater.installApk(context, file)
                        updateDialogState = when (res) {
                            InstallLaunchResult.LAUNCHED -> UpdateDialogState.ReadyToInstall
                            InstallLaunchResult.NEEDS_PERMISSION -> UpdateDialogState.NeedsInstallPermission
                            InstallLaunchResult.FAILED -> UpdateDialogState.Failed("Could not launch Android installer")
                        }
                    } else {
                        startUpdateDownload()
                    }
                },
                onSkipVersion = {
                    updateInfo?.tagName?.let { store.setSkippedUpdateTag(it) }
                    showUpdateDialog = false
                    Toast.makeText(context, "Skipped ${updateInfo?.tagName.orEmpty()} — check anytime in Settings", Toast.LENGTH_SHORT).show()
                },
                onDismiss = { showUpdateDialog = false }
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

            FilePreviewDialog(
                target = previewTarget,
                onOpenExternal = { item ->
                    val uriStr = item.uriString
                    if (uriStr != null) {
                        try {
                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(uriStr), item.mimeType.ifBlank { "*/*" })
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(viewIntent)
                        } catch (_: Exception) {
                            Toast.makeText(context, "No app available to open ${item.name}", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(context, "File unavailable", Toast.LENGTH_SHORT).show()
                    }
                },
                onResend = { item ->
                    val uriStr = item.uriString
                    if (uriStr != null) {
                        if (queuedFiles.none { it.uriString == uriStr }) {
                            queuedFiles.add(
                                SharedFileItem(
                                    uriString = uriStr,
                                    name = item.name,
                                    sizeBytes = item.sizeBytes,
                                    mimeType = item.mimeType
                                )
                            )
                        }
                        engine.startDiscoveryAndServer(queuedFiles.toList())
                        selectedTab = AppTab.SEND
                        previewTarget = null
                    } else {
                        Toast.makeText(context, "Original file unavailable", Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { previewTarget = null }
            )

            // Back-press confirmation when Wormhole is waiting or transferring
            AnimatedVisibility(
                visible = showWormholeBackDialog,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(140))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.74f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showWormholeBackDialog = false }
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(28.dp))
                            .background(SenseiColors.Carbon)
                            .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(28.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x22F59E0B))
                                .border(1.dp, Color(0x55F59E0B), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Wormhole is still active",
                            color = SenseiColors.Titanium,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (backgroundAllowed) {
                                "Going back or closing Sensei Share will cancel your live Wormhole connection. Tap Run in Background to keep it alive while you leave."
                            } else {
                                "Going back or closing Sensei Share will cancel your live Wormhole connection. Grant Background Permission so Android keeps it running."
                            },
                            color = SenseiColors.Silver.copy(alpha = 0.85f),
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(SenseiColors.Titanium)
                                .senseiBounceClick { runWormholeInBackground() },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = SenseiColors.Obsidian,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (backgroundAllowed) "RUN IN BACKGROUND" else "ALLOW BACKGROUND PERMISSION",
                                    color = SenseiColors.Obsidian,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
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
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(SenseiColors.Graphite)
                                    .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(14.dp))
                                    .senseiBounceClick { showWormholeBackDialog = false },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "STAY",
                                    color = SenseiColors.Silver,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x26EF4444))
                                    .border(1.dp, Color(0x55EF4444), RoundedCornerShape(14.dp))
                                    .senseiBounceClick {
                                        showWormholeBackDialog = false
                                        if (wormholeTransfer != null) {
                                            wormhole.cancelActiveTransfer()
                                        } else {
                                            wormhole.closeSession(clearOverlay = true)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "CANCEL",
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Optional App Lock screen sits above every sheet/modal when enabled in Settings
            AppLockOverlay(
                visible = appLocked && settings.appLockEnabled,
                errorMessage = appLockError,
                onUnlockClick = triggerUnlock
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
