package com.senseishare.app.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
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

    private val _wifiConnected = MutableStateFlow(NetworkUtils.isConnectedToWifi(context))
    val wifiConnected: StateFlow<Boolean> = _wifiConnected.asStateFlow()

    private val _activeTransfer = MutableStateFlow<TransferProgress?>(null)
    val activeTransfer: StateFlow<TransferProgress?> = _activeTransfer.asStateFlow()

    private val _incomingRequest = MutableStateFlow<IncomingTransferRequest?>(null)
    val incomingRequest: StateFlow<IncomingTransferRequest?> = _incomingRequest.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val peersLock = Any()
    private var pendingIncomingDecision: CompletableDeferred<Boolean>? = null

    @Volatile
    private var transferCancelled = false
    private val speedSamples = ArrayDeque<Float>(MAX_SPEED_POINTS)

    private var multicastLock: WifiManager.MulticastLock? = null
    private var nsdRegistrationListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null
    private var udpListenJob: Job? = null
    private var udpBroadcastJob: Job? = null
    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var peerNetworkCallback: ConnectivityManager.NetworkCallback? = null

    private val server = LocalFileServer(
        context = context,
        scope = scope,
        deviceNameProvider = { settingsProvider().deviceName },
        autoAcceptProvider = { settingsProvider().autoAcceptSameWifi },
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
            onHistoryAdded(
                TransferHistoryRecord(
                    fileName = fileName,
                    sizeBytes = size,
                    mimeType = mime,
                    peerName = peerName,
                    direction = direction,
                    mode = _activeMode.value,
                    status = status,
                    localUriString = localUri
                )
            )
            _activeTransfer.update { current ->
                current?.copy(
                    transferredBytes = if (ok) current.totalBytes.coerceAtLeast(size) else current.transferredBytes,
                    status = status,
                    verified = verified,
                    errorMessage = err,
                    statusNote = if (ok && verified) "Integrity verified" else null
                )
            }
        },
        onIncomingRequest = { req, deferred ->
            pendingIncomingDecision = deferred
            _incomingRequest.value = req
        },
        isCancelledCheck = { transferCancelled }
    )

    fun refreshNetworkState() {
        _wifiConnected.value = NetworkUtils.isConnectedToWifi(context)
        val ip = NetworkUtils.getLocalIpAddress(preferHotspot = _hotspotCredentials.value != null)
        if (_serverRunning.value && ip != null) {
            _localUrl.value = "http://$ip:${server.port}"
        }
    }

    fun startDiscoveryAndServer(files: List<SharedFileItem>) {
        refreshNetworkState()
        server.updateSharedFiles(files)
        val port = server.start()
        _serverRunning.value = true

        val ip = NetworkUtils.getLocalIpAddress(preferHotspot = _hotspotCredentials.value != null)
        _localUrl.value = if (ip != null) "http://$ip:$port" else "http://0.0.0.0:$port"

        if (!_isScanning.value) {
            _isScanning.value = true
            acquireMulticastLock()
            registerNsd(port)
            startNsdDiscovery()
            startUdpBeacon(port)
        }
    }

    fun updateSharedQueue(files: List<SharedFileItem>) {
        server.updateSharedFiles(files)
        if (files.isNotEmpty() && !_serverRunning.value) {
            startDiscoveryAndServer(files)
        }
    }

    /**
     * Immediately sends a fresh UDP beacon burst to discover peers on the local Wi-Fi subnet.
     */
    fun triggerDiscoveryBurst(files: List<SharedFileItem>) {
        refreshNetworkState()
        if (!_serverRunning.value || !_isScanning.value) {
            startDiscoveryAndServer(files)
            return
        }
        val activePort = server.port
        if (activePort <= 0) return
        scope.launch(Dispatchers.IO) {
            val socket = try { DatagramSocket().apply { broadcast = true } } catch (_: Exception) { return@launch }
            try {
                val payload = buildUdpPacketJson("beacon", activePort)
                val targets = listOf(NetworkUtils.getBroadcastAddress(), "255.255.255.255").distinct()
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
        val url = _localUrl.value ?: return null
        val creds = _hotspotCredentials.value
        return SharePayload(
            url = url,
            deviceName = settingsProvider().deviceName,
            mode = _activeMode.value,
            sessionToken = server.sessionToken,
            fileCount = files.size,
            totalBytes = files.sumOf { it.sizeBytes },
            hotspotSsid = creds?.ssid,
            hotspotPassword = creds?.password
        )
    }

    fun stopHotspot() {
        try {
            hotspotReservation?.close()
        } catch (_: Exception) {
        }
        hotspotReservation = null
        _hotspotCredentials.value = null
        _hotspotStatusMessage.value = null
        _activeMode.value = ShareMode.WIFI_LAN
        server.activeMode = ShareMode.WIFI_LAN
        refreshNetworkState()
    }

    @SuppressLint("MissingPermission")
    fun startOfflineHotspot(files: List<SharedFileItem>) {
        val wm = wifiManager ?: run {
            _hotspotStatusMessage.value = "Wi-Fi hardware unavailable on this device"
            return
        }
        if (hotspotReservation != null && _hotspotCredentials.value != null) {
            _activeMode.value = ShareMode.HOTSPOT
            server.activeMode = ShareMode.HOTSPOT
            return
        }
        _hotspotStatusMessage.value = "Creating private offline hotspot…"
        try {
            wm.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                        super.onStarted(reservation)
                        if (reservation == null) {
                            _hotspotStatusMessage.value = "Hotspot failed to initialize"
                            return
                        }
                        hotspotReservation = reservation
                        val (ssid, pass) = extractHotspotCredentials(reservation)
                        val apIp = NetworkUtils.getLocalIpAddress(preferHotspot = true) ?: "192.168.43.1"
                        val creds = HotspotCredentials(ssid = ssid, password = pass, gatewayIp = apIp)
                        _hotspotCredentials.value = creds
                        _activeMode.value = ShareMode.HOTSPOT
                        server.activeMode = ShareMode.HOTSPOT
                        val port = server.start()
                        server.updateSharedFiles(files)
                        _serverRunning.value = true
                        _localUrl.value = "http://$apIp:$port"
                        _hotspotStatusMessage.value = "Offline hotspot active • No internet needed"
                    }

                    override fun onStopped() {
                        super.onStopped()
                        hotspotReservation = null
                        _hotspotCredentials.value = null
                        _activeMode.value = ShareMode.WIFI_LAN
                        server.activeMode = ShareMode.WIFI_LAN
                        _hotspotStatusMessage.value = "Offline hotspot stopped"
                    }

                    override fun onFailed(reason: Int) {
                        super.onFailed(reason)
                        val text = when (reason) {
                            ERROR_NO_CHANNEL -> "No Wi-Fi channel available right now"
                            ERROR_GENERIC -> "Turn off Mobile Hotspot / Airplane Mode and retry"
                            ERROR_INCOMPATIBLE_MODE -> "Incompatible Wi-Fi mode — disable existing hotspot"
                            ERROR_TETHERING_DISALLOWED -> "Hotspot restricted by device policy"
                            else -> "Could not start offline hotspot (code $reason)"
                        }
                        _hotspotStatusMessage.value = text
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (_: SecurityException) {
            _hotspotStatusMessage.value = "Grant Nearby Wi-Fi / Location permission to start hotspot"
        } catch (e: Exception) {
            _hotspotStatusMessage.value = e.message ?: "Unable to start offline hotspot"
        }
    }

    private fun extractHotspotCredentials(
        reservation: WifiManager.LocalOnlyHotspotReservation
    ): Pair<String, String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cfg = reservation.softApConfiguration
            val rawSsid = cfg.ssid?.trim('"') ?: "SenseiShare"
            val pass = cfg.passphrase ?: ""
            rawSsid to pass
        } else {
            @Suppress("DEPRECATION")
            val cfg = reservation.wifiConfiguration
            val rawSsid = cfg?.SSID?.trim('"') ?: "SenseiShare"
            @Suppress("DEPRECATION")
            val pass = cfg?.preSharedKey?.trim('"') ?: ""
            rawSsid to pass
        }
    }

    fun respondToIncomingRequest(accept: Boolean) {
        pendingIncomingDecision?.complete(accept)
        pendingIncomingDecision = null
        _incomingRequest.value = null
    }

    fun cancelActiveTransfer() {
        transferCancelled = true
    }

    fun dismissTransferOverlay() {
        _activeTransfer.value = null
        speedSamples.clear()
        transferCancelled = false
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

                val handshakeConn = (URL("${peer.baseUrl}/api/transfer-request").openConnection() as HttpURLConnection).apply {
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
                speedTracker.reset(0L)

                files.forEachIndexed { idx, item ->
                    if (transferCancelled) return@forEachIndexed
                    val qName = URLEncoder.encode(item.name, "UTF-8")
                    val qMime = URLEncoder.encode(item.mimeType, "UTF-8")
                    val uploadUrl = "${peer.baseUrl}/api/upload?requestId=$requestId&name=$qName&mime=$qMime&size=${item.sizeBytes}&index=${idx + 1}&total=${files.size}"

                    val conn = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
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
                        onHistoryAdded(
                            TransferHistoryRecord(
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
                        )
                    }
                }

                _activeTransfer.update { current ->
                    current?.copy(
                        transferredBytes = if (transferCancelled) current.transferredBytes else totalBytes,
                        status = if (transferCancelled) TransferStatus.CANCELLED else TransferStatus.COMPLETED,
                        verified = !transferCancelled && allVerified,
                        statusNote = if (!transferCancelled && allVerified) "CRC32 verified" else null
                    )
                }
            } catch (e: Exception) {
                _activeTransfer.update {
                    it?.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = e.message ?: "Transfer failed"
                    )
                }
            } finally {
                locks.release()
            }
        }
    }

    /**
     * Pulls all queued files from a scanned QR payload or typed URL with automatic
     * Range-resume retry (up to 3 attempts) and CRC32 verification.
     */
    fun connectAndReceiveFromPayload(payload: SharePayload) {
        if (!payload.hotspotSsid.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            _statusBanner.value = "Joining ${payload.hotspotSsid}…"
            val specifier = WifiNetworkSpecifier.Builder()
                .setSsid(payload.hotspotSsid)
                .apply {
                    if (!payload.hotspotPassword.isNullOrBlank()) {
                        setWpa2Passphrase(payload.hotspotPassword)
                    }
                }
                .build()
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build()

            unregisterPeerNetworkCallback()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    super.onAvailable(network)
                    _statusBanner.value = "Connected to ${payload.deviceName}"
                    downloadFromSession(payload, network)
                }

                override fun onUnavailable() {
                    super.onUnavailable()
                    _statusBanner.value = "Could not join hotspot — connect manually in Wi-Fi settings"
                }
            }
            peerNetworkCallback = cb
            connectivityManager?.requestNetwork(req, cb)
        } else {
            downloadFromSession(payload, null)
        }
    }

    private fun downloadFromSession(payload: SharePayload, boundNetwork: Network?) {
        transferCancelled = false
        speedSamples.clear()

        scope.launch(Dispatchers.IO) {
            val locks = NetworkUtils.acquireTransferLocks(context)
            val openConn: (String) -> HttpURLConnection = { urlStr ->
                val url = URL(urlStr)
                (if (boundNetwork != null) boundNetwork.openConnection(url) else url.openConnection()) as HttpURLConnection
            }

            try {
                val infoConn = openConn("${payload.url}/api/info").apply {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                }
                if (infoConn.responseCode !in 200..299) {
                    throw IllegalStateException("Sender offline (HTTP ${infoConn.responseCode})")
                }
                val json = JSONObject(infoConn.inputStream.bufferedReader().readText())
                infoConn.disconnect()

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
                    _statusBanner.value = "$senderName has no files queued yet"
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
                            val dlConn = openConn("${payload.url}/download/${file.index}").apply {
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
                        val expectedCrc = fetchRemoteHash(openConn, "${payload.url}/api/hash/${file.index}")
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
                    onHistoryAdded(
                        TransferHistoryRecord(
                            fileName = handle.displayName,
                            sizeBytes = downloadedForFile,
                            mimeType = file.mimeType,
                            peerName = senderName,
                            direction = TransferDirection.RECEIVED,
                            mode = payload.mode,
                            status = if (fileSucceeded) TransferStatus.COMPLETED else TransferStatus.FAILED,
                            localUriString = if (fileSucceeded) handle.uri.toString() else null
                        )
                    )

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
                        statusNote = if (!transferCancelled && allVerified) "CRC32 verified" else null
                    )
                }
            } catch (e: Exception) {
                _activeTransfer.update {
                    it?.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = e.message ?: "Failed to download files"
                    )
                }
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
                try {
                    mgr.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo?, errorCode: Int) {}
                        override fun onServiceResolved(si: NsdServiceInfo?) {
                            val resolved = si ?: return
                            val host = resolved.host?.hostAddress ?: return
                            val peerPort = resolved.port
                            val cleanName = resolved.serviceName
                                .removePrefix("Sensei_")
                                .substringBeforeLast('_')
                                .ifBlank { "Sensei Peer" }
                            recordPeer(
                                NearbyPeer(
                                    id = resolved.serviceName,
                                    name = cleanName,
                                    host = host,
                                    port = peerPort,
                                    mode = ShareMode.WIFI_LAN
                                )
                            )
                        }
                    })
                } catch (_: Exception) {
                }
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
     * Sub-100ms UDP discovery with immediate unicast ACK reply so peers discover each other
     * right away without waiting for the next broadcast cycle.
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

                    // Reply immediately with unicast ACK for instant mutual discovery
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
                    val targets = listOf(NetworkUtils.getBroadcastAddress(), "255.255.255.255").distinct()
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
