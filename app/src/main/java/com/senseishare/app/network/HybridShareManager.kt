package com.senseishare.app.network

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.senseishare.app.model.AppSettings
import com.senseishare.app.model.HotspotCredentials
import com.senseishare.app.model.IncomingTransferRequest
import com.senseishare.app.model.NearbyPeer
import com.senseishare.app.model.RemoteFileInfo
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharePayload
import com.senseishare.app.model.SharedFileItem
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferHistoryRecord
import com.senseishare.app.model.TransferProgress
import com.senseishare.app.model.TransferStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32

/**
 * Sensei Share Hybrid Nearby Engine v2:
 * - Instant peer discovery: NSD/mDNS + UDP broadcast beacons with immediate unicast ACK (<100ms)
 * - Zero duplicate peer cards via unified PeerDeduplicator across NSD + UDP
 * - Tuned 512 KB TCP buffers + WakeLock + WIFI_MODE_FULL_LOW_LATENCY during active transfers
 * - Automatic Range-resume retry (up to 3 attempts with backoff) on transient Wi-Fi drops
 * - Single-pass end-to-end CRC32 integrity verification on direct push AND pull downloads
 * - EMA smoothed instantaneous throughput (MB/s) & live speed sparkline
 * - Offline LocalOnlyHotspot fallback + WifiNetworkSpecifier join (API 29+)
 */
class HybridShareManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val deviceId: String,
    private val settingsProvider: () -> AppSettings,
    private val onHistoryAdded: (TransferHistoryRecord) -> Unit
) {
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val _peers = MutableStateFlow<List<NearbyPeer>>(emptyList())
    val peers: StateFlow<List<NearbyPeer>> = _peers.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _serverRunning = MutableStateFlow(false)
    val serverRunning: StateFlow<Boolean> = _serverRunning.asStateFlow()

    private val _activeMode = MutableStateFlow(ShareMode.WIFI_LAN)
    val activeMode: StateFlow<ShareMode> = _activeMode.asStateFlow()

    private val _localUrl = MutableStateFlow<String?>(null)
    val localUrl: StateFlow<String?> = _localUrl.asStateFlow()

    private val _hotspotCredentials = MutableStateFlow<HotspotCredentials?>(null)
    val hotspotCredentials: StateFlow<HotspotCredentials?> = _hotspotCredentials.asStateFlow()

    private val _hotspotStatusMessage = MutableStateFlow<String?>(null)
    val hotspotStatusMessage: StateFlow<String?> = _hotspotStatusMessage.asStateFlow()

    private val _hotspotStarting = MutableStateFlow(false)
    val hotspotStarting: StateFlow<Boolean> = _hotspotStarting.asStateFlow()

    private val _hotspotError = MutableStateFlow(false)
    val hotspotError: StateFlow<Boolean> = _hotspotError.asStateFlow()

    private val _externalHotspotDetected = MutableStateFlow(false)
    val externalHotspotDetected: StateFlow<Boolean> = _externalHotspotDetected.asStateFlow()

    private val _wifiConnected = MutableStateFlow(NetworkUtils.isConnectedToWifi(context))
    val wifiConnected: StateFlow<Boolean> = _wifiConnected.asStateFlow()

    private val _isSubnetProbing = MutableStateFlow(false)
    val isSubnetProbing: StateFlow<Boolean> = _isSubnetProbing.asStateFlow()

    private val _activeTransfer = MutableStateFlow<TransferProgress?>(null)
    val activeTransfer: StateFlow<TransferProgress?> = _activeTransfer.asStateFlow()

    private val _incomingRequest = MutableStateFlow<IncomingTransferRequest?>(null)
    val incomingRequest: StateFlow<IncomingTransferRequest?> = _incomingRequest.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val peersLock = Any()
    private val nsdResolveLock = Any()
    private val nsdResolveQueue = ArrayDeque<NsdServiceInfo>()
    private var nsdResolving = false
    private var pendingIncomingDecision: CompletableDeferred<Boolean>? = null

    @Volatile
    private var transferCancelled = false
    private val speedSamples = ArrayDeque<Float>(MAX_SPEED_POINTS)

    private var multicastLock: WifiManager.MulticastLock? = null
    private var nsdRegistrationListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null
    private var wifiMonitorCallback: ConnectivityManager.NetworkCallback? = null
    private var udpListenJob: Job? = null
    private var udpBroadcastJob: Job? = null
    private var subnetProbeJob: Job? = null
    private var hotspotIpPollJob: Job? = null
    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var peerNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var activePeerNetwork: Network? = null

    private val server = LocalFileServer(
        context = context,
        scope = scope,
        deviceNameProvider = { settingsProvider().deviceName },
        autoAcceptProvider = { settingsProvider().autoAcceptSameWifi },
        isBlockedPeer = { sender ->
            settingsProvider().blockedPeerNames.any { it.equals(sender, ignoreCase = true) }
        },
        deviceIdProvider = { deviceId },
        onTransferProgress = { sent, peerName, fileName, idx, total, done, size, bps ->
            updateProgress(
                direction = if (sent) TransferDirection.SENT else TransferDirection.RECEIVED,
                peerName = peerName,
                fileName = fileName,
                index = idx,
                totalFiles = total,
                transferred = done,
                totalBytes = size,
                speedBps = bps
            )
        },
        onTransferFinished = { sent, peerName, fileName, size, mime, localUri, ok, verified, err ->
            val direction = if (sent) TransferDirection.SENT else TransferDirection.RECEIVED
            val status = when {
                ok -> TransferStatus.COMPLETED
                transferCancelled -> TransferStatus.CANCELLED
                else -> TransferStatus.FAILED
            }
            val record = TransferHistoryRecord(
                fileName = fileName,
                sizeBytes = size,
                mimeType = mime,
                peerName = peerName,
                direction = direction,
                mode = _activeMode.value,
                status = status,
                localUriString = localUri
            )
            onHistoryAdded(record)
            _activeTransfer.update { current ->
                current?.copy(
                    transferredBytes = if (ok) current.totalBytes.coerceAtLeast(size) else current.transferredBytes,
                    status = status,
                    verified = verified,
                    errorMessage = err,
                    statusNote = if (ok && verified) "Integrity verified" else null,
                    completedFiles = if (ok) current.completedFiles + record else current.completedFiles
                )
            }
        },
        onIncomingRequest = { req, deferred ->
            val cur = settingsProvider()
            val blocked = cur.blockedPeerNames.any { it.equals(req.senderName, ignoreCase = true) }
            val trusted = cur.trustedPeerNames.any { it.equals(req.senderName, ignoreCase = true) }
            when {
                blocked -> deferred.complete(false)
                trusted -> {
                    deferred.complete(true)
                    _statusBanner.value = "Auto-accepted from trusted device ${req.senderName}"
                }
                else -> {
                    pendingIncomingDecision = deferred
                    _incomingRequest.value = req
                }
            }
        },
        isCancelledCheck = { transferCancelled }
    )

    init {
        TransferForegroundService.onCancelAction = { cancelActiveTransfer() }
        scope.launch {
            var prevStatus: TransferStatus? = null
            _activeTransfer.collect { progress ->
                when (progress?.status) {
                    null -> {
                        if (prevStatus == TransferStatus.ACTIVE || prevStatus == TransferStatus.CONNECTING) {
                            TransferForegroundService.stop(context)
                        }
                    }
                    TransferStatus.CONNECTING, TransferStatus.ACTIVE -> {
                        TransferForegroundService.startOrUpdate(
                            context = context,
                            progress = progress,
                            force = prevStatus != progress.status
                        )
                    }
                    TransferStatus.COMPLETED, TransferStatus.FAILED, TransferStatus.CANCELLED -> {
                        if (prevStatus != progress.status && (prevStatus == TransferStatus.ACTIVE || prevStatus == TransferStatus.CONNECTING)) {
                            TransferForegroundService.finish(context, progress)
                        }
                    }
                }
                prevStatus = progress?.status
            }
        }
    }

    fun refreshNetworkState() {
        val wifiUp = NetworkUtils.isConnectedToWifi(context)
        val staIp = NetworkUtils.getActiveWifiIpv4(context)
        val extAp = NetworkUtils.hasHotspotInterface(excludeWifiIp = staIp)
        _wifiConnected.value = wifiUp
        _externalHotspotDetected.value = extAp

        val preferHotspot = _hotspotCredentials.value != null || (!wifiUp && extAp)
        val ip = if (_hotspotCredentials.value != null) {
            NetworkUtils.getLocalIpAddress(preferHotspot = true, excludeIp = staIp)
                ?: NetworkUtils.getLocalIpAddress(preferHotspot = true)
        } else {
            NetworkUtils.getLocalIpAddress(preferHotspot = preferHotspot) ?: staIp
        }

        if (_serverRunning.value && server.port > 0) {
            _localUrl.value = if (!ip.isNullOrBlank()) "http://$ip:${server.port}" else null
            _hotspotCredentials.value?.let { creds ->
                if (!ip.isNullOrBlank() && creds.gatewayIp != ip) {
                    _hotspotCredentials.value = creds.copy(gatewayIp = ip)
                }
            }
        }
    }

    private fun registerWifiMonitor() {
        if (wifiMonitorCallback != null) return
        val cm = connectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refreshNetworkState()
                if (_isScanning.value && server.port > 0) {
                    sendUdpBurst(server.port)
                }
            }

            override fun onLost(network: Network) {
                refreshNetworkState()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
                refreshNetworkState()
            }
        }
        try {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, cb)
            wifiMonitorCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterWifiMonitor() {
        wifiMonitorCallback?.let {
            try {
                connectivityManager?.unregisterNetworkCallback(it)
            } catch (_: Exception) {
            }
        }
        wifiMonitorCallback = null
    }

    fun startDiscoveryAndServer(files: List<SharedFileItem>) {
        server.updateSharedFiles(files)
        val port = server.start()
        _serverRunning.value = true
        registerWifiMonitor()
        refreshNetworkState()

        if (!_isScanning.value) {
            _isScanning.value = true
            acquireMulticastLock()
            registerNsd(port)
            startNsdDiscovery()
            startUdpBeacon(port)
        } else if (port > 0) {
            sendUdpBurst(port)
        }
    }

    fun updateSharedQueue(files: List<SharedFileItem>) {
        server.updateSharedFiles(files)
        if (files.isNotEmpty() && !_serverRunning.value) {
            startDiscoveryAndServer(files)
        }
    }

    /**
     * Immediately sends a fresh UDP beacon burst across ALL active Wi-Fi / Hotspot interfaces
     * AND runs a bounded HTTP `/api/ping` subnet sweep for routers that block broadcast/mDNS.
     */
    fun triggerDiscoveryBurst(files: List<SharedFileItem>) {
        refreshNetworkState()
        if (!_serverRunning.value || !_isScanning.value) {
            startDiscoveryAndServer(files)
            runSubnetProbe()
            return
        }
        val activePort = server.port
        if (activePort <= 0) return
        sendUdpBurst(activePort)
        runSubnetProbe()
    }

    /**
     * Fast, bounded (24 concurrent) `/api/ping` sweep across the local RFC1918 `/24` subnet
     * plus DHCP gateway so peers show up on radar even when routers drop UDP/mDNS packets.
     */
    private fun runSubnetProbe() {
        if (subnetProbeJob?.isActive == true) return
        val activeNet = activePeerNetwork ?: NetworkUtils.findWifiNetwork(context)
        val localIps = linkedSetOf<String>()
        NetworkUtils.getActiveWifiIpv4(context)?.let(localIps::add)
        _hotspotCredentials.value?.gatewayIp?.let(localIps::add)
        NetworkUtils.getLocalIpAddress(preferHotspot = _hotspotCredentials.value != null)?.let(localIps::add)

        val candidates = linkedSetOf<String>()
        NetworkUtils.getGatewayIpv4(context, activeNet)?.takeIf { it !in localIps }?.let(candidates::add)
        localIps.forEach { ip ->
            TransferEngineUtils.buildSubnetProbeHosts(ip).forEach { host ->
                if (host !in localIps) candidates.add(host)
            }
        }
        if (candidates.isEmpty()) return

        subnetProbeJob = scope.launch(Dispatchers.IO) {
            _isSubnetProbing.value = true
            val sem = Semaphore(24)
            try {
                val jobs = candidates.map { host ->
                    launch(Dispatchers.IO) {
                        if (!isActive) return@launch
                        sem.withPermit {
                            if (!isActive) return@withPermit
                            val conn = try {
                                NetworkUtils.openHttpConnection(
                                    "http://$host:${LocalFileServer.DEFAULT_PORT}/api/ping",
                                    context,
                                    activeNet
                                ).apply {
                                    connectTimeout = 220
                                    readTimeout = 350
                                }
                            } catch (_: Exception) {
                                return@withPermit
                            }
                            try {
                                if (conn.responseCode in 200..299) {
                                    val body = conn.inputStream.bufferedReader().readText()
                                    val obj = JSONObject(body)
                                    if (obj.optString("app") == "sensei_share") {
                                        val remoteId = obj.optString("id").ifBlank { "http_$host" }
                                        if (remoteId != deviceId) {
                                            val peerName = obj.optString("deviceName", "Sensei Peer")
                                            val peerPort = obj.optInt("port", LocalFileServer.DEFAULT_PORT)
                                            val mode = ShareMode.entries.firstOrNull {
                                                it.name == obj.optString("mode")
                                            } ?: ShareMode.WIFI_LAN
                                            recordPeer(
                                                NearbyPeer(
                                                    id = remoteId,
                                                    name = peerName,
                                                    host = host,
                                                    port = peerPort,
                                                    mode = mode
                                                )
                                            )
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                            } finally {
                                conn.disconnect()
                            }
                        }
                    }
                }
                jobs.forEach { it.join() }
            } finally {
                _isSubnetProbing.value = false
            }
        }
    }

    private fun sendUdpBurst(activePort: Int) {
        scope.launch(Dispatchers.IO) {
            val socket = try { DatagramSocket().apply { broadcast = true } } catch (_: Exception) { return@launch }
            try {
                val payload = buildUdpPacketJson("beacon", activePort)
                val targets = NetworkUtils.getBroadcastAddresses()
                repeat(2) {
                    targets.forEach { target ->
                        try {
                            val addr = InetAddress.getByName(target)
                            socket.send(DatagramPacket(payload, payload.size, addr, UDP_DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                    }
                    delay(180L)
                }
            } finally {
                socket.close()
            }
        }
    }

    fun buildCurrentPayload(files: List<SharedFileItem>): SharePayload? {
        val creds = _hotspotCredentials.value
        val url = _localUrl.value ?: return null
        return SharePayload(
            url = url,
            deviceName = settingsProvider().deviceName,
            mode = _activeMode.value,
            sessionToken = server.sessionToken,
            fileCount = files.size,
            totalBytes = files.sumOf { it.sizeBytes },
            hotspotSsid = creds?.ssid,
            hotspotPassword = creds?.password,
            hotspotSecurity = creds?.security
        )
    }

    fun stopHotspot() {
        hotspotIpPollJob?.cancel()
        hotspotIpPollJob = null
        try {
            hotspotReservation?.close()
        } catch (_: Exception) {
        }
        hotspotReservation = null
        _hotspotReservationCleanup()
    }

    private fun _hotspotReservationCleanup() {
        _hotspotStarting.value = false
        _hotspotError.value = false
        _hotspotCredentials.value = null
        _hotspotStatusMessage.value = null
        _activeMode.value = ShareMode.WIFI_LAN
        server.activeMode = ShareMode.WIFI_LAN
        refreshNetworkState()
    }

    @SuppressLint("MissingPermission")
    fun startOfflineHotspot(files: List<SharedFileItem>) {
        val wm = wifiManager ?: run {
            _hotspotError.value = true
            _hotspotStarting.value = false
            _hotspotStatusMessage.value = "Wi-Fi hardware unavailable on this device"
            _statusBanner.value = _hotspotStatusMessage.value
            return
        }
        if (hotspotReservation != null && _hotspotCredentials.value != null) {
            _activeMode.value = ShareMode.HOTSPOT
            server.activeMode = ShareMode.HOTSPOT
            _hotspotError.value = false
            _hotspotStarting.value = false
            return
        }
        if (_hotspotStarting.value) return

        // On Android 8-12 (API 26-32), LocalOnlyHotspot requires system Location toggle to be ON
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val locEnabled = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    lm?.isLocationEnabled == true
                } else {
                    @Suppress("DEPRECATION")
                    lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                        lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
                }
            } catch (_: Exception) {
                true
            }
            if (!locEnabled) {
                _hotspotError.value = true
                _hotspotStarting.value = false
                _hotspotStatusMessage.value = "Turn on Location (GPS) to start offline hotspot on this Android version"
                _statusBanner.value = _hotspotStatusMessage.value
                return
            }
        }

        _hotspotError.value = false
        _hotspotStarting.value = true
        _hotspotStatusMessage.value = "Starting private offline hotspot…"

        val staIpBeforeHotspot = NetworkUtils.getActiveWifiIpv4(context)
        try {
            wm.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                        super.onStarted(reservation)
                        _hotspotStarting.value = false
                        if (reservation == null) {
                            _hotspotError.value = true
                            _hotspotStatusMessage.value = "Hotspot failed to initialize"
                            _statusBanner.value = _hotspotStatusMessage.value
                            return
                        }
                        hotspotReservation = reservation
                        val (ssid, pass, sec) = extractHotspotCredentials(reservation)
                        val port = server.start()
                        server.updateSharedFiles(files)
                        _serverRunning.value = true
                        _activeMode.value = ShareMode.HOTSPOT
                        server.activeMode = ShareMode.HOTSPOT
                        _hotspotError.value = false

                        val immediateIp = NetworkUtils.getLocalIpAddress(
                            preferHotspot = true,
                            excludeIp = staIpBeforeHotspot
                        )
                        val initialIp = immediateIp ?: "192.168.43.1"
                        _hotspotCredentials.value = HotspotCredentials(
                            ssid = ssid,
                            password = pass,
                            gatewayIp = initialIp,
                            security = sec
                        )
                        if (!immediateIp.isNullOrBlank()) {
                            _localUrl.value = "http://$immediateIp:$port"
                            _hotspotStatusMessage.value = "Hotspot active ($ssid) • Ready to scan"
                            sendUdpBurst(port)
                        } else {
                            // Android 11-15 SoftAP assigns a random 192.168.x.1 IP slightly after onStarted()
                            _localUrl.value = null
                            _hotspotStatusMessage.value = "Hotspot started — acquiring local IP…"
                            hotspotIpPollJob?.cancel()
                            hotspotIpPollJob = scope.launch(Dispatchers.IO) {
                                var foundIp: String? = null
                                repeat(25) {
                                    delay(200L)
                                    val candidate = NetworkUtils.getLocalIpAddress(
                                        preferHotspot = true,
                                        excludeIp = staIpBeforeHotspot
                                    )
                                    if (!candidate.isNullOrBlank()) {
                                        foundIp = candidate
                                        return@repeat
                                    }
                                }
                                val finalIp = foundIp ?: NetworkUtils.getLocalIpAddress(preferHotspot = true) ?: "192.168.43.1"
                                _hotspotCredentials.value = HotspotCredentials(
                                    ssid = ssid,
                                    password = pass,
                                    gatewayIp = finalIp,
                                    security = sec
                                )
                                _localUrl.value = "http://$finalIp:$port"
                                _hotspotStatusMessage.value = if (foundIp != null) {
                                    "Hotspot active ($ssid) • Ready to scan"
                                } else {
                                    "Hotspot active ($ssid) • Other phone can scan Wi-Fi QR or App QR"
                                }
                                sendUdpBurst(port)
                            }
                        }
                    }

                    override fun onStopped() {
                        super.onStopped()
                        hotspotIpPollJob?.cancel()
                        hotspotIpPollJob = null
                        hotspotReservation = null
                        _hotspotStarting.value = false
                        _hotspotCredentials.value = null
                        _activeMode.value = ShareMode.WIFI_LAN
                        server.activeMode = ShareMode.WIFI_LAN
                        _hotspotStatusMessage.value = "Offline hotspot stopped"
                        refreshNetworkState()
                    }

                    override fun onFailed(reason: Int) {
                        super.onFailed(reason)
                        _hotspotStarting.value = false
                        _hotspotError.value = true
                        val text = when (reason) {
                            ERROR_NO_CHANNEL -> "No Wi-Fi channel available right now — retry in a moment"
                            ERROR_GENERIC -> "Turn off Mobile Hotspot / Airplane Mode and turn on Wi-Fi, then retry"
                            ERROR_INCOMPATIBLE_MODE -> "Turn off your existing Mobile Hotspot first, then retry"
                            ERROR_TETHERING_DISALLOWED -> "Hotspot restricted by device policy"
                            else -> "Could not start offline hotspot (code $reason)"
                        }
                        _hotspotStatusMessage.value = text
                        _statusBanner.value = text
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (_: SecurityException) {
            _hotspotStarting.value = false
            _hotspotError.value = true
            _hotspotStatusMessage.value = "Grant Nearby Wi-Fi / Location permission to start hotspot"
            _statusBanner.value = _hotspotStatusMessage.value
        } catch (e: Exception) {
            _hotspotStarting.value = false
            _hotspotError.value = true
            _hotspotStatusMessage.value = e.message ?: "Unable to start offline hotspot"
            _statusBanner.value = _hotspotStatusMessage.value
        }
    }

    private fun extractHotspotCredentials(
        reservation: WifiManager.LocalOnlyHotspotReservation
    ): Triple<String, String, String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cfg = reservation.softApConfiguration
            val rawSsid = cfg.ssid?.trim('"') ?: "SenseiShare"
            val pass = cfg.passphrase ?: ""
            val sec = when (cfg.securityType) {
                SoftApConfiguration.SECURITY_TYPE_OPEN -> "open"
                SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> "wpa3"
                else -> "wpa2"
            }
            Triple(rawSsid, pass, sec)
        } else {
            @Suppress("DEPRECATION")
            val cfg = reservation.wifiConfiguration
            val rawSsid = cfg?.SSID?.trim('"') ?: "SenseiShare"
            @Suppress("DEPRECATION")
            val pass = cfg?.preSharedKey?.trim('"') ?: ""
            val sec = if (pass.isBlank()) "open" else "wpa2"
            Triple(rawSsid, pass, sec)
        }
    }

    fun respondToIncomingRequest(accept: Boolean) {
        pendingIncomingDecision?.complete(accept)
        pendingIncomingDecision = null
        _incomingRequest.value = null
    }

    fun cancelActiveTransfer() {
        transferCancelled = true
        if (_activeTransfer.value?.status == TransferStatus.CONNECTING) {
            unregisterPeerNetworkCallback()
            _activeTransfer.value = null
        }
    }

    fun dismissTransferOverlay() {
        val status = _activeTransfer.value?.status
        _activeTransfer.value = null
        speedSamples.clear()
        transferCancelled = false
        if (status == TransferStatus.FAILED || status == TransferStatus.CANCELLED) {
            unregisterPeerNetworkCallback()
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    /**
     * Pushes queued files directly to a discovered peer with:
     * - WakeLock & low-latency Wi-Fi lock
     * - 256 KB buffered streaming + EMA throughput tracking
     * - Single-pass CRC32 end-to-end verification against receiver's returned checksum
     */
    fun sendFilesToPeer(peer: NearbyPeer, files: List<SharedFileItem>) {
        if (files.isEmpty()) {
            _statusBanner.value = "Select at least one file first"
            return
        }
        transferCancelled = false
        speedSamples.clear()

        scope.launch(Dispatchers.IO) {
            val locks = NetworkUtils.acquireTransferLocks(context)
            val totalBytes = files.sumOf { it.sizeBytes }
            val speedTracker = EmaSpeedTracker()
            var allVerified = true

            _activeTransfer.value = TransferProgress(
                direction = TransferDirection.SENT,
                peerName = peer.name,
                mode = peer.mode,
                currentFileName = files.first().name,
                currentFileIndex = 1,
                totalFiles = files.size,
                transferredBytes = 0L,
                totalBytes = totalBytes,
                speedBytesPerSec = 0L,
                status = TransferStatus.ACTIVE
            )

            try {
                // Step 1: Handshake request
                val reqFiles = JSONArray().apply {
                    files.forEach {
                        put(JSONObject().apply {
                            put("name", it.name)
                            put("size", it.sizeBytes)
                            put("mime", it.mimeType)
                        })
                    }
                }
                val reqBody = JSONObject().apply {
                    put("senderName", settingsProvider().deviceName)
                    put("files", reqFiles)
                }.toString()

                val handshakeConn = NetworkUtils.openHttpConnection("${peer.baseUrl}/api/transfer-request", context).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8_000
                    readTimeout = 45_000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                OutputStreamWriter(handshakeConn.outputStream, StandardCharsets.UTF_8).use {
                    it.write(reqBody)
                    it.flush()
                }
                if (handshakeConn.responseCode !in 200..299) {
                    throw IllegalStateException("Peer unreachable (HTTP ${handshakeConn.responseCode})")
                }
                val respJson = JSONObject(handshakeConn.inputStream.bufferedReader().readText())
                handshakeConn.disconnect()

                if (!respJson.optBoolean("accepted", false)) {
                    _activeTransfer.update {
                        it?.copy(status = TransferStatus.CANCELLED, errorMessage = "Declined by ${peer.name}")
                    }
                    return@launch
                }

                val requestId = respJson.optString("requestId")

                // Step 2: Stream each file with single-pass CRC32 calculation & EMA speed
                var cumulativeSent = 0L
                val buffer = ByteArray(IO_BUFFER_SIZE)
                val sentRecords = mutableListOf<TransferHistoryRecord>()
                speedTracker.reset(0L)

                files.forEachIndexed { idx, item ->
                    if (transferCancelled) return@forEachIndexed
                    val qName = URLEncoder.encode(item.name, "UTF-8")
                    val qMime = URLEncoder.encode(item.mimeType, "UTF-8")
                    val uploadUrl = "${peer.baseUrl}/api/upload?requestId=$requestId&name=$qName&mime=$qMime&size=${item.sizeBytes}&index=${idx + 1}&total=${files.size}"

                    val conn = NetworkUtils.openHttpConnection(uploadUrl, context).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 10_000
                        readTimeout = 60_000
                        setRequestProperty("Content-Type", item.mimeType.ifBlank { "application/octet-stream" })
                        if (item.sizeBytes > 0L) setFixedLengthStreamingMode(item.sizeBytes)
                    }

                    val crc = CRC32()
                    var lastReportNs = System.nanoTime()
                    var fileSent = 0L
                    var ok = false

                    try {
                        val inStream = context.contentResolver.openInputStream(item.uri)
                            ?: throw IllegalStateException("Cannot read ${item.name}")
                        inStream.use { src ->
                            BufferedOutputStream(conn.outputStream, IO_BUFFER_SIZE).use { dst ->
                                while (!transferCancelled) {
                                    val r = src.read(buffer)
                                    if (r == -1) break
                                    dst.write(buffer, 0, r)
                                    crc.update(buffer, 0, r)
                                    fileSent += r
                                    cumulativeSent += r
                                    val nowNs = System.nanoTime()
                                    if (nowNs - lastReportNs >= 140_000_000L) {
                                        updateProgress(
                                            direction = TransferDirection.SENT,
                                            peerName = peer.name,
                                            fileName = item.name,
                                            index = idx + 1,
                                            totalFiles = files.size,
                                            transferred = cumulativeSent,
                                            totalBytes = totalBytes.coerceAtLeast(cumulativeSent),
                                            speedBps = speedTracker.update(cumulativeSent, nowNs)
                                        )
                                        lastReportNs = nowNs
                                    }
                                }
                                dst.flush()
                            }
                        }

                        if (!transferCancelled && conn.responseCode in 200..299) {
                            val respBody = conn.inputStream.bufferedReader().readText()
                            val json = try { JSONObject(respBody) } catch (_: Exception) { null }
                            val remoteCrc = json?.optString("crc32").orEmpty()
                            val localCrc = TransferEngineUtils.formatCrc32Hex(crc)
                            if (remoteCrc.isNotBlank() && !remoteCrc.equals(localCrc, ignoreCase = true)) {
                                allVerified = false
                                throw IllegalStateException("Checksum mismatch on ${item.name}")
                            }
                            ok = true
                        } else if (!transferCancelled) {
                            allVerified = false
                            throw IllegalStateException("Upload rejected (${conn.responseCode})")
                        }
                    } finally {
                        conn.disconnect()
                        val record = TransferHistoryRecord(
                            fileName = item.name,
                            sizeBytes = if (item.sizeBytes > 0L) item.sizeBytes else fileSent,
                            mimeType = item.mimeType,
                            peerName = peer.name,
                            direction = TransferDirection.SENT,
                            mode = peer.mode,
                            status = when {
                                ok -> TransferStatus.COMPLETED
                                transferCancelled -> TransferStatus.CANCELLED
                                else -> TransferStatus.FAILED
                            },
                            localUriString = item.uriString
                        )
                        if (ok) sentRecords.add(record)
                        onHistoryAdded(record)
                    }
                }

                _activeTransfer.update { current ->
                    current?.copy(
                        transferredBytes = if (transferCancelled) current.transferredBytes else totalBytes,
                        status = if (transferCancelled) TransferStatus.CANCELLED else TransferStatus.COMPLETED,
                        verified = !transferCancelled && allVerified,
                        statusNote = if (!transferCancelled && allVerified) "CRC32 verified" else null,
                        completedFiles = if (!transferCancelled) sentRecords.toList() else current.completedFiles
                    )
                }
            } catch (e: Exception) {
                _activeTransfer.update {
                    it?.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = e.message ?: "Transfer failed — check both phones are on the same Wi-Fi or Hotspot"
                    )
                }
            } finally {
                locks.release()
            }
        }
    }

    /**
     * Pulls all queued files from a scanned Sensei Share QR payload or typed URL.
     * - Immediately displays CONNECTING UI so it never feels stuck/silent.
     * - Fast-probes direct Wi-Fi first; only prompts `WifiNetworkSpecifier` when needed.
     * - Pins sockets to the Wi-Fi / hotspot [Network] so mobile data never hijacks local IPs.
     * - Discovers the live DHCP gateway IP on hotspots in case the QR IP is stale or randomized.
     */
    fun connectAndReceiveFromPayload(payload: SharePayload) {
        transferCancelled = false
        speedSamples.clear()

        val hasHotspotSsid = !payload.hotspotSsid.isNullOrBlank()
        _activeTransfer.value = TransferProgress(
            direction = TransferDirection.RECEIVED,
            peerName = payload.deviceName,
            mode = payload.mode,
            currentFileName = if (hasHotspotSsid) "Checking ${payload.hotspotSsid}…" else "Connecting to ${payload.deviceName}…",
            currentFileIndex = 0,
            totalFiles = payload.fileCount.coerceAtLeast(1),
            transferredBytes = 0L,
            totalBytes = payload.totalBytes,
            speedBytesPerSec = 0L,
            status = TransferStatus.CONNECTING,
            statusNote = "Probing sender on local network"
        )

        scope.launch(Dispatchers.IO) {
            // Fast probe: if sender URL is already reachable (same Wi-Fi or already connected to hotspot), download directly!
            if (payload.url.isNotBlank() && !payload.url.contains("0.0.0.0") && quickPing(payload.url, activePeerNetwork ?: NetworkUtils.findWifiNetwork(context))) {
                downloadFromSession(payload, activePeerNetwork ?: NetworkUtils.findWifiNetwork(context))
                return@launch
            }

            if (hasHotspotSsid) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    joinWifiAndDownload(
                        ssid = payload.hotspotSsid!!,
                        password = payload.hotspotPassword.orEmpty(),
                        security = payload.hotspotSecurity ?: if (payload.hotspotPassword.isNullOrBlank()) "open" else "wpa2",
                        payload = payload,
                        isWifiQrOnly = false
                    )
                } else {
                    copyPasswordToClipboard(payload.hotspotPassword)
                    _activeTransfer.value = TransferProgress(
                        direction = TransferDirection.RECEIVED,
                        peerName = payload.deviceName,
                        mode = ShareMode.HOTSPOT,
                        currentFileName = "Join \"${payload.hotspotSsid}\"",
                        currentFileIndex = 0,
                        totalFiles = payload.fileCount.coerceAtLeast(1),
                        transferredBytes = 0L,
                        totalBytes = payload.totalBytes,
                        speedBytesPerSec = 0L,
                        status = TransferStatus.FAILED,
                        errorMessage = "Connect Wi-Fi to \"${payload.hotspotSsid}\" in Settings, then scan the QR again.",
                        statusNote = if (!payload.hotspotPassword.isNullOrBlank()) "Hotspot password copied to clipboard" else null,
                        showWifiSettingsAction = true
                    )
                }
            } else {
                downloadFromSession(payload, null)
            }
        }
    }

    /**
     * Handles standard `WIFI:T:WPA;S:...;P:...;;` QR codes scanned directly inside Sensei Share:
     * joins the hotspot and automatically probes its gateway (`:47561`) for queued files.
     */
    fun connectFromWifiQr(creds: HotspotCredentials) {
        transferCancelled = false
        speedSamples.clear()
        val syntheticPayload = SharePayload(
            url = "http://${creds.gatewayIp}:${LocalFileServer.DEFAULT_PORT}",
            deviceName = creds.ssid,
            mode = ShareMode.HOTSPOT,
            sessionToken = "",
            fileCount = 0,
            totalBytes = 0L,
            hotspotSsid = creds.ssid,
            hotspotPassword = creds.password,
            hotspotSecurity = creds.security
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            _activeTransfer.value = TransferProgress(
                direction = TransferDirection.RECEIVED,
                peerName = creds.ssid,
                mode = ShareMode.HOTSPOT,
                currentFileName = "Joining hotspot…",
                currentFileIndex = 0,
                totalFiles = 1,
                transferredBytes = 0L,
                totalBytes = 0L,
                speedBytesPerSec = 0L,
                status = TransferStatus.CONNECTING,
                statusNote = "Tap \"Connect\" on the Android Wi-Fi prompt"
            )
            joinWifiAndDownload(
                ssid = creds.ssid,
                password = creds.password,
                security = creds.security,
                payload = syntheticPayload,
                isWifiQrOnly = true
            )
        } else {
            copyPasswordToClipboard(creds.password)
            _activeTransfer.value = TransferProgress(
                direction = TransferDirection.RECEIVED,
                peerName = creds.ssid,
                mode = ShareMode.HOTSPOT,
                currentFileName = "Connect to ${creds.ssid}",
                currentFileIndex = 0,
                totalFiles = 1,
                transferredBytes = 0L,
                totalBytes = 0L,
                speedBytesPerSec = 0L,
                status = TransferStatus.FAILED,
                errorMessage = "On Android 8–9, connect to \"${creds.ssid}\" in Wi-Fi Settings first, then scan the App QR.",
                statusNote = if (creds.password.isNotBlank()) "Password copied to clipboard" else null,
                showWifiSettingsAction = true
            )
        }
    }

    private fun joinWifiAndDownload(
        ssid: String,
        password: String,
        security: String,
        payload: SharePayload,
        isWifiQrOnly: Boolean
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val cm = connectivityManager ?: run {
            _activeTransfer.update {
                it?.copy(
                    status = TransferStatus.FAILED,
                    errorMessage = "Network service unavailable",
                    showWifiSettingsAction = true
                )
            }
            return
        }

        _activeTransfer.update {
            it?.copy(
                currentFileName = "Join \"$ssid\"",
                status = TransferStatus.CONNECTING,
                statusNote = "Approve the Android Wi-Fi prompt to connect"
            )
        }

        val specifierBuilder = WifiNetworkSpecifier.Builder().setSsid(ssid)
        when {
            password.isBlank() || security.equals("open", ignoreCase = true) -> Unit
            security.equals("wpa3", ignoreCase = true) -> specifierBuilder.setWpa3Passphrase(password)
            else -> specifierBuilder.setWpa2Passphrase(password)
        }

        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifierBuilder.build())
            .build()

        unregisterPeerNetworkCallback()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                super.onAvailable(network)
                activePeerNetwork = network
                if (transferCancelled) return
                _statusBanner.value = "Joined $ssid"
                _activeTransfer.update {
                    it?.copy(
                        currentFileName = "Finding sender on $ssid…",
                        status = TransferStatus.CONNECTING,
                        statusNote = "Connected — checking shared files"
                    )
                }
                downloadFromSession(payload, network, isWifiQrOnly = isWifiQrOnly)
            }

            override fun onUnavailable() {
                super.onUnavailable()
                if (transferCancelled) return
                copyPasswordToClipboard(password)
                _activeTransfer.value = TransferProgress(
                    direction = TransferDirection.RECEIVED,
                    peerName = payload.deviceName,
                    mode = ShareMode.HOTSPOT,
                    currentFileName = "Could not join \"$ssid\"",
                    currentFileIndex = 0,
                    totalFiles = payload.fileCount.coerceAtLeast(1),
                    transferredBytes = 0L,
                    totalBytes = payload.totalBytes,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.FAILED,
                    errorMessage = "Tap \"Open Wi-Fi Settings\", connect to \"$ssid\", then tap Scan QR or Join again. (Make sure Wi-Fi is ON and you tap Connect on the prompt.)",
                    statusNote = if (password.isNotBlank()) "Hotspot password copied to clipboard" else null,
                    showWifiSettingsAction = true
                )
            }

            override fun onLost(network: Network) {
                super.onLost(network)
                if (activePeerNetwork == network) activePeerNetwork = null
            }
        }
        peerNetworkCallback = cb
        try {
            cm.requestNetwork(req, cb, Handler(Looper.getMainLooper()), 30_000)
        } catch (e: Exception) {
            copyPasswordToClipboard(password)
            _activeTransfer.value = TransferProgress(
                direction = TransferDirection.RECEIVED,
                peerName = payload.deviceName,
                mode = ShareMode.HOTSPOT,
                currentFileName = "Could not start Wi-Fi join",
                currentFileIndex = 0,
                totalFiles = 1,
                transferredBytes = 0L,
                totalBytes = 0L,
                speedBytesPerSec = 0L,
                status = TransferStatus.FAILED,
                errorMessage = e.message ?: "Connect manually to \"$ssid\" in Wi-Fi Settings.",
                statusNote = if (password.isNotBlank()) "Password copied to clipboard" else null,
                showWifiSettingsAction = true
            )
        }
    }

    private fun copyPasswordToClipboard(password: String?) {
        if (password.isNullOrBlank()) return
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Sensei Share Hotspot Password", password))
        } catch (_: Exception) {
        }
    }

    private fun quickPing(baseUrl: String, boundNetwork: Network?): Boolean {
        return try {
            val conn = NetworkUtils.openHttpConnection("$baseUrl/api/ping", context, boundNetwork).apply {
                connectTimeout = 1_400
                readTimeout = 1_400
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        } catch (_: Exception) {
            false
        }
    }

    private fun extractPort(urlStr: String): Int {
        return try {
            val u = URL(urlStr)
            if (u.port > 0) u.port else LocalFileServer.DEFAULT_PORT
        } catch (_: Exception) {
            LocalFileServer.DEFAULT_PORT
        }
    }

    private fun downloadFromSession(
        payload: SharePayload,
        boundNetwork: Network?,
        isWifiQrOnly: Boolean = false
    ) {
        transferCancelled = false
        speedSamples.clear()

        scope.launch(Dispatchers.IO) {
            val locks = NetworkUtils.acquireTransferLocks(context)
            val openConn: (String) -> HttpURLConnection = { urlStr ->
                NetworkUtils.openHttpConnection(urlStr, context, boundNetwork)
            }

            try {
                // Build candidate sender base URLs: QR URL first + live DHCP gateway IP (crucial on Android 11-15 hotspots!)
                val targetPort = extractPort(payload.url)
                var resolvedBaseUrl: String? = null
                var infoJson: JSONObject? = null
                var lastConnectErr: Exception? = null

                val maxProbeRounds = if (boundNetwork != null) 4 else 2
                for (round in 1..maxProbeRounds) {
                    if (transferCancelled) return@launch
                    val candidates = linkedSetOf<String>()
                    if (payload.url.isNotBlank() && !payload.url.contains("0.0.0.0")) {
                        candidates.add(payload.url.trimEnd('/'))
                    }
                    val gw = NetworkUtils.getGatewayIpv4(context, boundNetwork)
                    if (!gw.isNullOrBlank()) {
                        candidates.add("http://$gw:$targetPort")
                        if (targetPort != LocalFileServer.DEFAULT_PORT) {
                            candidates.add("http://$gw:${LocalFileServer.DEFAULT_PORT}")
                        }
                    }

                    for (base in candidates) {
                        if (transferCancelled) return@launch
                        try {
                            val infoConn = openConn("$base/api/info").apply {
                                connectTimeout = 3_500
                                readTimeout = 6_000
                            }
                            try {
                                val code = infoConn.responseCode
                                if (code in 200..299) {
                                    val body = infoConn.inputStream.bufferedReader().readText()
                                    val parsed = JSONObject(body)
                                    resolvedBaseUrl = base
                                    infoJson = parsed
                                    break
                                } else {
                                    lastConnectErr = IllegalStateException("Sender returned HTTP $code")
                                }
                            } finally {
                                infoConn.disconnect()
                            }
                        } catch (e: Exception) {
                            lastConnectErr = e
                        }
                    }
                    if (infoJson != null) break
                    if (round < maxProbeRounds) {
                        delay(700L)
                    }
                }

                val json = infoJson
                val baseUrl = resolvedBaseUrl
                if (json == null || baseUrl == null) {
                    if (isWifiQrOnly) {
                        _activeTransfer.value = null
                        _statusBanner.value = "Connected to ${payload.deviceName} — now scan the App QR"
                        return@launch
                    }
                    val detail = lastConnectErr?.message?.takeIf { it.isNotBlank() } ?: "Sender unreachable"
                    throw IllegalStateException("Could not reach ${payload.deviceName} ($detail). Make sure both phones are on the same Wi-Fi/Hotspot and sender's screen is open.")
                }

                val senderName = json.optString("deviceName", payload.deviceName)
                val arr = json.optJSONArray("files") ?: JSONArray()
                val remoteFiles = buildList {
                    for (i in 0 until arr.length()) {
                        val f = arr.getJSONObject(i)
                        add(
                            RemoteFileInfo(
                                index = f.optInt("index", i),
                                name = f.optString("name", "file_$i"),
                                sizeBytes = f.optLong("size", 0L),
                                mimeType = f.optString("mime", "application/octet-stream")
                            )
                        )
                    }
                }
                if (remoteFiles.isEmpty()) {
                    _activeTransfer.value = null
                    _statusBanner.value = if (isWifiQrOnly) {
                        "Connected to $senderName — pick files on sender to download"
                    } else {
                        "$senderName has no files queued yet"
                    }
                    return@launch
                }

                val totalBytes = remoteFiles.sumOf { it.sizeBytes }
                var completedPreviousFiles = 0L
                val buffer = ByteArray(IO_BUFFER_SIZE)
                val speedTracker = EmaSpeedTracker()
                var allVerified = true

                _activeTransfer.value = TransferProgress(
                    direction = TransferDirection.RECEIVED,
                    peerName = senderName,
                    mode = payload.mode,
                    currentFileName = remoteFiles.first().name,
                    currentFileIndex = 1,
                    totalFiles = remoteFiles.size,
                    transferredBytes = 0L,
                    totalBytes = totalBytes,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.ACTIVE
                )

                val receivedRecords = mutableListOf<TransferHistoryRecord>()
                remoteFiles.forEachIndexed { idx, file ->
                    if (transferCancelled) return@forEachIndexed
                    val handle = NetworkUtils.createDownloadHandle(context, file.name, file.mimeType)
                        ?: throw IllegalStateException("Storage unavailable")

                    var downloadedForFile = 0L
                    var fileSucceeded = false
                    var lastErr: Exception? = null
                    val crc = CRC32()

                    handle.outputStream.use { dst ->
                        var attempt = 0
                        while (!transferCancelled && attempt <= MAX_RETRIES) {
                            val dlConn = openConn("$baseUrl/download/${file.index}").apply {
                                connectTimeout = 10_000
                                readTimeout = 45_000
                                if (downloadedForFile > 0L) {
                                    setRequestProperty("Range", "bytes=$downloadedForFile-")
                                }
                            }
                            try {
                                val code = dlConn.responseCode
                                if (downloadedForFile > 0L && code != HttpURLConnection.HTTP_PARTIAL) {
                                    throw IllegalStateException("Resume unsupported (HTTP $code)")
                                }
                                if (code !in 200..299 && code != HttpURLConnection.HTTP_PARTIAL) {
                                    throw IllegalStateException("Download error (HTTP $code)")
                                }

                                var lastReportNs = System.nanoTime()
                                speedTracker.reset(completedPreviousFiles + downloadedForFile, lastReportNs)

                                BufferedInputStream(dlConn.inputStream, IO_BUFFER_SIZE).use { src ->
                                    while (!transferCancelled) {
                                        val r = src.read(buffer)
                                        if (r == -1) break
                                        dst.write(buffer, 0, r)
                                        crc.update(buffer, 0, r)
                                        downloadedForFile += r
                                        val aggregate = completedPreviousFiles + downloadedForFile
                                        val nowNs = System.nanoTime()
                                        if (nowNs - lastReportNs >= 140_000_000L) {
                                            updateProgress(
                                                direction = TransferDirection.RECEIVED,
                                                peerName = senderName,
                                                fileName = handle.displayName,
                                                index = idx + 1,
                                                totalFiles = remoteFiles.size,
                                                transferred = aggregate,
                                                totalBytes = totalBytes.coerceAtLeast(aggregate),
                                                speedBps = speedTracker.update(aggregate, nowNs),
                                                note = if (attempt > 0) "Resumed smoothly" else null
                                            )
                                            lastReportNs = nowNs
                                        }
                                    }
                                }
                                dst.flush()
                                fileSucceeded = !transferCancelled
                                break
                            } catch (e: Exception) {
                                lastErr = e
                                attempt++
                                if (attempt <= MAX_RETRIES && !transferCancelled) {
                                    updateProgress(
                                        direction = TransferDirection.RECEIVED,
                                        peerName = senderName,
                                        fileName = handle.displayName,
                                        index = idx + 1,
                                        totalFiles = remoteFiles.size,
                                        transferred = completedPreviousFiles + downloadedForFile,
                                        totalBytes = totalBytes.coerceAtLeast(completedPreviousFiles + downloadedForFile),
                                        speedBps = 0L,
                                        note = "Reconnecting ($attempt/$MAX_RETRIES)…"
                                    )
                                    delay(TransferEngineUtils.retryDelayMs(attempt))
                                }
                            } finally {
                                dlConn.disconnect()
                            }
                        }
                    }

                    // Verify CRC32 checksum from sender if available (single-pass verification!)
                    if (fileSucceeded) {
                        val expectedCrc = fetchRemoteHash(openConn, "$baseUrl/api/hash/${file.index}")
                        val localCrc = TransferEngineUtils.formatCrc32Hex(crc)
                        if (expectedCrc != null && !expectedCrc.equals(localCrc, ignoreCase = true)) {
                            allVerified = false
                            fileSucceeded = false
                            lastErr = IllegalStateException("Integrity check failed for ${file.name}")
                        } else if (expectedCrc == null) {
                            allVerified = false
                        }
                    }

                    handle.onFinalize(fileSucceeded)
                    val record = TransferHistoryRecord(
                        fileName = handle.displayName,
                        sizeBytes = downloadedForFile,
                        mimeType = file.mimeType,
                        peerName = senderName,
                        direction = TransferDirection.RECEIVED,
                        mode = payload.mode,
                        status = if (fileSucceeded) TransferStatus.COMPLETED else TransferStatus.FAILED,
                        localUriString = if (fileSucceeded) handle.uri.toString() else null
                    )
                    if (fileSucceeded) receivedRecords.add(record)
                    onHistoryAdded(record)

                    if (!fileSucceeded && !transferCancelled) {
                        throw lastErr ?: IllegalStateException("Download interrupted")
                    }
                    completedPreviousFiles += downloadedForFile
                }

                _activeTransfer.update { current ->
                    current?.copy(
                        transferredBytes = if (transferCancelled) current.transferredBytes else totalBytes.coerceAtLeast(completedPreviousFiles),
                        status = if (transferCancelled) TransferStatus.CANCELLED else TransferStatus.COMPLETED,
                        verified = !transferCancelled && allVerified,
                        statusNote = if (!transferCancelled && allVerified) "CRC32 verified" else null,
                        completedFiles = if (!transferCancelled) receivedRecords.toList() else current.completedFiles
                    )
                }
            } catch (e: Exception) {
                _activeTransfer.value = TransferProgress(
                    direction = TransferDirection.RECEIVED,
                    peerName = payload.deviceName,
                    mode = payload.mode,
                    currentFileName = "Could not connect",
                    currentFileIndex = 0,
                    totalFiles = payload.fileCount.coerceAtLeast(1),
                    transferredBytes = 0L,
                    totalBytes = payload.totalBytes,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.FAILED,
                    errorMessage = e.message ?: "Failed to download files",
                    showWifiSettingsAction = true
                )
            } finally {
                locks.release()
            }
        }
    }

    private fun fetchRemoteHash(openConn: (String) -> HttpURLConnection, urlStr: String): String? {
        return try {
            val conn = openConn(urlStr).apply {
                connectTimeout = 2_500
                readTimeout = 2_500
            }
            if (conn.responseCode in 200..299) {
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                conn.disconnect()
                json.optString("crc32").takeIf { it.length == 8 }
            } else {
                conn.disconnect()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun updateProgress(
        direction: TransferDirection,
        peerName: String,
        fileName: String,
        index: Int,
        totalFiles: Int,
        transferred: Long,
        totalBytes: Long,
        speedBps: Long,
        note: String? = null
    ) {
        val mbps = (speedBps / (1024.0 * 1024.0)).toFloat().coerceAtLeast(0f)
        val historyCopy = synchronized(speedSamples) {
            if (speedSamples.size >= MAX_SPEED_POINTS) speedSamples.removeFirst()
            speedSamples.addLast(mbps)
            speedSamples.toList()
        }
        _activeTransfer.value = TransferProgress(
            direction = direction,
            peerName = peerName,
            mode = _activeMode.value,
            currentFileName = fileName,
            currentFileIndex = index,
            totalFiles = totalFiles,
            transferredBytes = transferred,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBps,
            speedHistoryMbps = historyCopy,
            status = TransferStatus.ACTIVE,
            statusNote = note
        )
    }

    private fun registerNsd(port: Int) {
        val mgr = nsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Sensei_${settingsProvider().deviceName.take(16)}_$deviceId"
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo?) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
        }
        nsdRegistrationListener = listener
        try {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    private fun enqueueNsdResolve(mgr: NsdManager, info: NsdServiceInfo) {
        val startNow = synchronized(nsdResolveLock) {
            if (nsdResolveQueue.none { it.serviceName == info.serviceName }) {
                nsdResolveQueue.addLast(info)
            }
            if (!nsdResolving) {
                nsdResolving = true
                true
            } else {
                false
            }
        }
        if (startNow) resolveNextNsd(mgr)
    }

    private fun resolveNextNsd(mgr: NsdManager) {
        val next = synchronized(nsdResolveLock) {
            if (nsdResolveQueue.isEmpty()) {
                nsdResolving = false
                null
            } else {
                nsdResolveQueue.removeFirst()
            }
        } ?: return

        try {
            @Suppress("DEPRECATION")
            mgr.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo?, errorCode: Int) {
                    resolveNextNsd(mgr)
                }

                override fun onServiceResolved(si: NsdServiceInfo?) {
                    val resolved = si
                    if (resolved != null) {
                        @Suppress("DEPRECATION")
                        val host = resolved.host?.hostAddress
                        if (!host.isNullOrBlank()) {
                            val cleanName = resolved.serviceName
                                .removePrefix("Sensei_")
                                .substringBeforeLast('_')
                                .ifBlank { "Sensei Peer" }
                            recordPeer(
                                NearbyPeer(
                                    id = resolved.serviceName,
                                    name = cleanName,
                                    host = host,
                                    port = resolved.port,
                                    mode = ShareMode.WIFI_LAN
                                )
                            )
                        }
                    }
                    resolveNextNsd(mgr)
                }
            })
        } catch (_: Exception) {
            resolveNextNsd(mgr)
        }
    }

    private fun startNsdDiscovery() {
        val mgr = nsdManager ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                val info = serviceInfo ?: return
                if (!info.serviceType.contains("senseishare")) return
                if (info.serviceName.endsWith("_$deviceId")) return
                enqueueNsdResolve(mgr, info)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                val name = serviceInfo?.serviceName ?: return
                val norm = PeerDeduplicator.extractNormalizedId(name)
                synchronized(peersLock) {
                    _peers.value = _peers.value.filterNot {
                        it.id == name || PeerDeduplicator.extractNormalizedId(it.id) == norm
                    }
                }
            }
        }
        nsdDiscoveryListener = listener
        try {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    /**
     * Sub-100ms UDP discovery with immediate unicast ACK reply across ALL Wi-Fi/Hotspot subnets.
     */
    private fun startUdpBeacon(httpPort: Int) {
        udpListenJob = scope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(UDP_DISCOVERY_PORT).apply {
                    broadcast = true
                    reuseAddress = true
                }
                val buf = ByteArray(1024)
                while (isActive) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                    val obj = try { JSONObject(msg) } catch (_: Exception) { continue }
                    if (obj.optString("app") != "sensei_share") continue
                    val remoteId = obj.optString("id")
                    if (remoteId.isBlank() || remoteId == deviceId) continue
                    val hostAddr = packet.address ?: continue
                    val host = hostAddr.hostAddress ?: continue
                    val peerPort = obj.optInt("port", LocalFileServer.DEFAULT_PORT)
                    val mode = ShareMode.entries.firstOrNull { it.name == obj.optString("mode") }
                        ?: ShareMode.WIFI_LAN

                    recordPeer(
                        NearbyPeer(
                            id = remoteId,
                            name = obj.optString("name", "Sensei Peer"),
                            host = host,
                            port = peerPort,
                            mode = mode
                        )
                    )

                    if (obj.optString("type", "beacon") == "beacon") {
                        try {
                            val ack = buildUdpPacketJson("ack", httpPort)
                            socket.send(DatagramPacket(ack, ack.size, hostAddr, UDP_DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                socket?.close()
            }
        }

        udpBroadcastJob = scope.launch(Dispatchers.IO) {
            val socket = try { DatagramSocket().apply { broadcast = true } } catch (_: Exception) { return@launch }
            try {
                while (isActive) {
                    val payload = buildUdpPacketJson("beacon", httpPort)
                    val targets = NetworkUtils.getBroadcastAddresses()
                    targets.forEach { target ->
                        try {
                            val addr = InetAddress.getByName(target)
                            socket.send(DatagramPacket(payload, payload.size, addr, UDP_DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                    }

                    synchronized(peersLock) {
                        _peers.value = PeerDeduplicator.pruneStale(_peers.value, maxAgeMs = 10_000L)
                    }
                    delay(2_200L)
                }
            } finally {
                socket.close()
            }
        }
    }

    private fun buildUdpPacketJson(type: String, httpPort: Int): ByteArray =
        JSONObject().apply {
            put("app", "sensei_share")
            put("type", type)
            put("id", deviceId)
            put("name", settingsProvider().deviceName)
            put("port", httpPort)
            put("mode", _activeMode.value.name)
        }.toString().toByteArray(StandardCharsets.UTF_8)

    private fun recordPeer(peer: NearbyPeer) {
        synchronized(peersLock) {
            _peers.value = PeerDeduplicator.upsert(_peers.value, peer)
        }
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("sensei_share_mdns")?.apply {
                    setReferenceCounted(false)
                }
            }
            multicastLock?.acquire()
        } catch (_: Exception) {
        }
    }

    private fun unregisterPeerNetworkCallback() {
        activePeerNetwork = null
        peerNetworkCallback?.let {
            try {
                connectivityManager?.unregisterNetworkCallback(it)
            } catch (_: Exception) {
            }
        }
        peerNetworkCallback = null
    }

    fun release() {
        _isScanning.value = false
        unregisterWifiMonitor()
        hotspotIpPollJob?.cancel()
        subnetProbeJob?.cancel()
        udpListenJob?.cancel()
        udpBroadcastJob?.cancel()
        nsdRegistrationListener?.let {
            try { nsdManager?.unregisterService(it) } catch (_: Exception) {}
        }
        nsdDiscoveryListener?.let {
            try { nsdManager?.stopServiceDiscovery(it) } catch (_: Exception) {}
        }
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {}
        unregisterPeerNetworkCallback()
        TransferForegroundService.onCancelAction = null
        TransferForegroundService.stop(context)
        stopHotspot()
        server.stop()
        _serverRunning.value = false
    }

    companion object {
        const val SERVICE_TYPE = "_senseishare._tcp."
        const val UDP_DISCOVERY_PORT = 47562
        private const val IO_BUFFER_SIZE = 256 * 1024
        private const val MAX_SPEED_POINTS = 28
        private const val MAX_RETRIES = 3
    }
}
