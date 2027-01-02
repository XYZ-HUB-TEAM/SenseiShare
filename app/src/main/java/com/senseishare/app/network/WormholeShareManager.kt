package com.senseishare.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.PowerManager
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.AppSettings
import com.senseishare.app.model.IncomingTransferRequest
import com.senseishare.app.model.RemoteFileInfo
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharedFileItem
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferHistoryRecord
import com.senseishare.app.model.TransferProgress
import com.senseishare.app.model.TransferStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32

sealed class WormholeSessionState {
    data object Idle : WormholeSessionState()
    data class Creating(val message: String) : WormholeSessionState()
    data class Waiting(
        val code: String,
        val shareUrl: String,
        val expiresAtMs: Long,
        val turnEnabled: Boolean,
        val fileCount: Int,
        val totalBytes: Long,
        val peerState: String = "Waiting for receiver…"
    ) : WormholeSessionState()
    data class Error(val message: String) : WormholeSessionState()
}

private sealed class IncomingFrame {
    data class Text(val value: String) : IncomingFrame()
    data class Binary(val bytes: ByteArray) : IncomingFrame()
}

/**
 * Real encrypted WebRTC DataChannel P2P engine for Sensei Share Live Wormhole.
 *
 * - Lazily initializes native WebRTC only when a user opens/joins a Wormhole (zero startup penalty).
 * - Uses `remote-worker/` Cloudflare Worker strictly for 6-digit code handshake & ICE signaling.
 * - Zero file bytes ever touch any server; streams chunk-by-chunk directly into Downloads/SenseiShare.
 * - Supports both Android <-> Android AND Android -> iPhone/PC/Mac Web Receiver.
 */
class WormholeShareManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val deviceId: String,
    private val settingsProvider: () -> AppSettings,
    private val onHistoryAdded: (TransferHistoryRecord) -> Unit
) {
    private val signaling = WormholeSignalingClient()
    private val mqttClient = MqttSignalClient(scope)

    private val _sessionState = MutableStateFlow<WormholeSessionState>(WormholeSessionState.Idle)
    val sessionState: StateFlow<WormholeSessionState> = _sessionState.asStateFlow()

    private val _activeTransfer = MutableStateFlow<TransferProgress?>(null)
    val activeTransfer: StateFlow<TransferProgress?> = _activeTransfer.asStateFlow()

    private val _incomingRequest = MutableStateFlow<IncomingTransferRequest?>(null)
    val incomingRequest: StateFlow<IncomingTransferRequest?> = _incomingRequest.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var factory: PeerConnectionFactory? = null
    private val factoryLock = Any()

    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var sessionJob: Job? = null
    private var pollJob: Job? = null

    private var activeRoomCode: String? = null
    private var activeHostToken: String? = null
    private var activeServerUrl: String? = null
    private var instantMode: Boolean = false
    @Volatile
    private var instantTxTopic: String? = null
    private val instantTxReady = AtomicBoolean(false)
    @Volatile
    private var iceGatheringDone: CompletableDeferred<Unit>? = null
    private var isRoomDeleted = AtomicBoolean(false)
    private var cancelled = AtomicBoolean(false)
    private var remoteDescSet = AtomicBoolean(false)
    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
    private val pendingLocalCandidates = mutableListOf<IceCandidate>()
    private var acceptDecision: CompletableDeferred<Boolean>? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val networkReconnecting = AtomicBoolean(false)
    @Volatile
    private var lastNetworkHandle: Long = -1L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    init {
        scope.launch {
            var lastStatus: TransferStatus? = null
            _activeTransfer.collect { progress ->
                if (progress == null) {
                    if (lastStatus == TransferStatus.ACTIVE || lastStatus == TransferStatus.CONNECTING) {
                        TransferForegroundService.stop(context)
                    }
                    lastStatus = null
                    return@collect
                }
                if (progress.status == TransferStatus.ACTIVE || progress.status == TransferStatus.CONNECTING) {
                    TransferForegroundService.onCancelAction = { cancelActiveTransfer() }
                    TransferForegroundService.startOrUpdate(
                        context = context,
                        progress = progress,
                        force = lastStatus != progress.status
                    )
                } else if (lastStatus == TransferStatus.ACTIVE || lastStatus == TransferStatus.CONNECTING) {
                    TransferForegroundService.finish(context, progress)
                }
                lastStatus = progress.status
            }
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun dismissTransferOverlay() {
        _activeTransfer.value = null
    }

    suspend fun testServer(url: String): WormholeHealthResult = withContext(Dispatchers.IO) {
        signaling.checkHealth(url)
    }

    private fun ensureFactory(): PeerConnectionFactory {
        synchronized(factoryLock) {
            factory?.let { return it }
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .createInitializationOptions()
            )
            val created = PeerConnectionFactory.builder().createPeerConnectionFactory()
            factory = created
            return created
        }
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SenseiShare::WormholeWake")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(45 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }
        registerNetworkWatcher()
    }

    private fun releaseLocks() {
        unregisterNetworkWatcher()
        networkReconnecting.set(false)
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun registerNetworkWatcher() {
        if (networkCallback != null) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        lastNetworkHandle = try { cm.activeNetwork?.networkHandle ?: -1L } catch (_: Exception) { -1L }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val handle = try { network.networkHandle } catch (_: Exception) { -1L }
                val switched = lastNetworkHandle != -1L && handle != -1L && handle != lastNetworkHandle
                val wasLost = networkReconnecting.get()
                lastNetworkHandle = handle
                if ((switched || wasLost) && !cancelled.get()) {
                    val active = _activeTransfer.value
                    if (active != null && active.status == TransferStatus.ACTIVE) {
                        networkReconnecting.set(true)
                        _activeTransfer.value = active.copy(
                            statusNote = "Network changed — reconnecting P2P…"
                        )
                        try {
                            peerConnection?.restartIce()
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            override fun onLost(network: Network) {
                val active = _activeTransfer.value
                if (!cancelled.get() && active != null && active.status == TransferStatus.ACTIVE) {
                    networkReconnecting.set(true)
                    _activeTransfer.value = active.copy(
                        statusNote = "Network hiccup — waiting to reconnect…"
                    )
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkWatcher() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    private suspend fun waitForChannelRecovery(dc: DataChannel, maxWaitMs: Long = 15_000L): Boolean {
        if (dc.state() == DataChannel.State.OPEN && !networkReconnecting.get()) return true
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < maxWaitMs && !cancelled.get()) {
            val cur = _activeTransfer.value
            if (cur != null && cur.status == TransferStatus.ACTIVE) {
                val remaining = ((maxWaitMs - (System.currentTimeMillis() - start)) / 1000L).coerceAtLeast(1L)
                _activeTransfer.value = cur.copy(
                    speedBytesPerSec = 0L,
                    statusNote = "Network hiccup — reconnecting (${remaining}s)…"
                )
            }
            if (dc.state() == DataChannel.State.OPEN && !networkReconnecting.get()) {
                return true
            }
            delay(250L)
        }
        return dc.state() == DataChannel.State.OPEN
    }

    private fun toWebRtcIceServers(configs: List<IceServerConfig>): List<PeerConnection.IceServer> {
        return configs.map { cfg ->
            val builder = PeerConnection.IceServer.builder(cfg.urls)
            if (!cfg.username.isNullOrBlank()) builder.setUsername(cfg.username)
            if (!cfg.credential.isNullOrBlank()) builder.setPassword(cfg.credential)
            builder.createIceServer()
        }
    }

    private suspend fun PeerConnection.awaitCreateOffer(): SessionDescription {
        val deferred = CompletableDeferred<SessionDescription>()
        createOffer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) { deferred.complete(sdp) }
            override fun onSetSuccess() {}
            override fun onCreateFailure(err: String?) { deferred.completeExceptionally(IllegalStateException(err ?: "Offer creation failed")) }
            override fun onSetFailure(err: String?) {}
        }, MediaConstraints())
        return deferred.await()
    }

    private suspend fun PeerConnection.awaitCreateAnswer(): SessionDescription {
        val deferred = CompletableDeferred<SessionDescription>()
        createAnswer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) { deferred.complete(sdp) }
            override fun onSetSuccess() {}
            override fun onCreateFailure(err: String?) { deferred.completeExceptionally(IllegalStateException(err ?: "Answer creation failed")) }
            override fun onSetFailure(err: String?) {}
        }, MediaConstraints())
        return deferred.await()
    }

    private suspend fun PeerConnection.awaitSetLocal(sdp: SessionDescription) {
        val deferred = CompletableDeferred<Unit>()
        setLocalDescription(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onSetSuccess() { deferred.complete(Unit) }
            override fun onCreateFailure(err: String?) {}
            override fun onSetFailure(err: String?) { deferred.completeExceptionally(IllegalStateException(err ?: "setLocalDescription failed")) }
        }, sdp)
        deferred.await()
    }

    private suspend fun PeerConnection.awaitSetRemote(sdp: SessionDescription) {
        val deferred = CompletableDeferred<Unit>()
        setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onSetSuccess() { deferred.complete(Unit) }
            override fun onCreateFailure(err: String?) {}
            override fun onSetFailure(err: String?) { deferred.completeExceptionally(IllegalStateException(err ?: "setRemoteDescription failed")) }
        }, sdp)
        deferred.await()
    }

    private fun flushPendingRemoteCandidates(pc: PeerConnection) {
        val snapshot: List<IceCandidate>
        synchronized(pendingRemoteCandidates) {
            snapshot = pendingRemoteCandidates.toList()
            pendingRemoteCandidates.clear()
        }
        snapshot.forEach { cand ->
            try {
                pc.addIceCandidate(cand)
            } catch (_: Exception) {
            }
        }
    }

    private fun enqueueRemoteCandidate(candidate: IceCandidate) {
        val pc = peerConnection ?: return
        if (remoteDescSet.get()) {
            try {
                pc.addIceCandidate(candidate)
            } catch (_: Exception) {
            }
        } else {
            synchronized(pendingRemoteCandidates) {
                pendingRemoteCandidates.add(candidate)
            }
        }
    }

    private fun sendIceCandidateToServer(role: String, candidate: IceCandidate) {
        val code = activeRoomCode
        if (instantMode) {
            val topic = instantTxTopic
            if (code == null || topic == null || !instantTxReady.get()) {
                synchronized(pendingLocalCandidates) {
                    pendingLocalCandidates.add(candidate)
                }
                return
            }
            val msg = JSONObject().apply {
                put("t", "ice")
                put("role", role)
                put("sdpMid", candidate.sdpMid ?: "")
                put("sdpMLineIndex", candidate.sdpMLineIndex)
                put("candidate", candidate.sdp)
            }.toString()
            scope.launch(Dispatchers.IO) {
                mqttClient.publishEncrypted(code, topic, msg)
            }
            return
        }
        val server = activeServerUrl
        if (server == null || code == null) {
            synchronized(pendingLocalCandidates) {
                pendingLocalCandidates.add(candidate)
            }
            return
        }
        val payload = JSONObject().apply {
            put("sdpMid", candidate.sdpMid ?: "")
            put("sdpMLineIndex", candidate.sdpMLineIndex)
            put("candidate", candidate.sdp)
        }.toString()
        scope.launch(Dispatchers.IO) {
            try {
                signaling.postSignal(server, code, role, activeHostToken, "candidate", payload)
            } catch (_: Exception) {
            }
        }
    }

    private fun flushPendingLocalCandidates(role: String) {
        val snapshot: List<IceCandidate>
        synchronized(pendingLocalCandidates) {
            snapshot = pendingLocalCandidates.toList()
            pendingLocalCandidates.clear()
        }
        snapshot.forEach { sendIceCandidateToServer(role, it) }
    }

    private fun deleteRoomOnce() {
        val server = activeServerUrl ?: return
        val code = activeRoomCode ?: return
        val token = activeHostToken ?: return
        if (isRoomDeleted.compareAndSet(false, true)) {
            scope.launch(Dispatchers.IO) {
                signaling.deleteRoom(server, code, token)
            }
        }
    }

    private fun sendControl(dc: DataChannel?, json: String): Boolean {
        if (dc == null || dc.state() != DataChannel.State.OPEN) return false
        return try {
            val bytes = json.toByteArray(Charsets.UTF_8)
            dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
        } catch (_: Exception) {
            false
        }
    }

    private fun baseObserver(
        role: String,
        onDataChannelOpened: ((DataChannel) -> Unit)? = null,
        onStateText: ((String) -> Unit)? = null,
        onConnectionFailed: (() -> Unit)? = null
    ) = object : PeerConnection.Observer {
        override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}

        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
            when (state) {
                PeerConnection.IceConnectionState.CHECKING -> onStateText?.invoke("Connecting P2P tunnel…")
                PeerConnection.IceConnectionState.DISCONNECTED -> {
                    val active = _activeTransfer.value
                    if (!cancelled.get() && active != null && active.status == TransferStatus.ACTIVE) {
                        networkReconnecting.set(true)
                        _activeTransfer.value = active.copy(
                            speedBytesPerSec = 0L,
                            statusNote = "Signal hiccup — auto-reconnecting…"
                        )
                    }
                }
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> {
                    if (networkReconnecting.getAndSet(false)) {
                        val active = _activeTransfer.value
                        if (active != null && active.status == TransferStatus.ACTIVE) {
                            _activeTransfer.value = active.copy(
                                statusNote = "Connection restored — resuming transfer"
                            )
                        }
                    }
                    onStateText?.invoke("Encrypted P2P tunnel open")
                }
                PeerConnection.IceConnectionState.FAILED -> onConnectionFailed?.invoke()
                else -> {}
            }
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
            if (newState == PeerConnection.PeerConnectionState.FAILED) {
                onConnectionFailed?.invoke()
            }
        }

        override fun onIceConnectionReceivingChange(p0: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) {
                iceGatheringDone?.complete(Unit)
            }
        }
        override fun onIceCandidate(candidate: IceCandidate) {
            sendIceCandidateToServer(role, candidate)
        }
        override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
        override fun onAddStream(p0: MediaStream?) {}
        override fun onRemoveStream(p0: MediaStream?) {}
        override fun onDataChannel(channel: DataChannel) {
            onDataChannelOpened?.invoke(channel)
        }
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
    }

    /**
     * Sender flow:
     * - Default (zero setup): opens an instant encrypted 6-digit Wormhole via dual-broker MQTT-WSS + WebRTC.
     * - Optional custom Worker URL: uses your self-hosted Cloudflare Worker + optional TURN relay.
     */
    fun startSending(files: List<SharedFileItem>) {
        if (files.isEmpty()) {
            _statusBanner.value = "Pick at least one file first"
            return
        }
        val rawServer = settingsProvider().wormholeServerUrl
        val serverUrl = WormholeProtocol.normalizeServerUrl(rawServer)
        if (serverUrl == null) {
            startInstantSending(files)
            return
        }

        closeSession(clearOverlay = true)
        instantMode = false
        instantTxTopic = null
        cancelled.set(false)
        isRoomDeleted.set(false)
        remoteDescSet.set(false)
        _sessionState.value = WormholeSessionState.Creating("Opening encrypted Wormhole…")

        val snapshot = files.toList()
        val remoteFiles = snapshot.mapIndexed { idx, item ->
            RemoteFileInfo(idx, item.name, item.sizeBytes, item.mimeType)
        }
        val totalBytes = snapshot.sumOf { it.sizeBytes }
        val senderName = settingsProvider().deviceName.ifBlank { "Sensei Device" }

        sessionJob = scope.launch(Dispatchers.IO) {
            try {
                // Fetch dynamic STUN/TURN list first so the initial SDP offer includes relay candidates if configured
                val iceServers = try {
                    signaling.checkHealth(serverUrl)
                    fetchIceServers(serverUrl)
                } catch (_: Exception) {
                    WormholeProtocol.DEFAULT_STUN_SERVERS
                }
                val pcFactory = ensureFactory()
                val rtcConfig = PeerConnection.RTCConfiguration(toWebRtcIceServers(iceServers)).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                }

                val channelOpenDeferred = CompletableDeferred<Unit>()
                val receiverAcceptDeferred = CompletableDeferred<Boolean>()
                acceptDecision = receiverAcceptDeferred
                var relayUsedHint = iceServers.any { it.isTurn }

                val pc = pcFactory.createPeerConnection(
                    rtcConfig,
                    baseObserver(
                        role = "sender",
                        onStateText = { note ->
                            val cur = _sessionState.value
                            if (cur is WormholeSessionState.Waiting) {
                                _sessionState.value = cur.copy(peerState = note)
                            }
                        },
                        onConnectionFailed = {
                            if (!cancelled.get() && !channelOpenDeferred.isCompleted) {
                                channelOpenDeferred.completeExceptionally(
                                    IllegalStateException("P2P connection failed (strict NAT). Enable TURN on your Worker or share on Wi-Fi.")
                                )
                            }
                        }
                    )
                ) ?: throw IllegalStateException("Could not create WebRTC PeerConnection")
                peerConnection = pc

                val dcInit = DataChannel.Init().apply { ordered = true }
                val dc = pc.createDataChannel(WormholeProtocol.DATA_CHANNEL_LABEL, dcInit)
                dataChannel = dc
                dc.registerObserver(object : DataChannel.Observer {
                    override fun onBufferedAmountChange(previousAmount: Long) {}
                    override fun onStateChange() {
                        if (dc.state() == DataChannel.State.OPEN && !channelOpenDeferred.isCompleted) {
                            channelOpenDeferred.complete(Unit)
                        } else if (dc.state() == DataChannel.State.CLOSED && !receiverAcceptDeferred.isCompleted) {
                            receiverAcceptDeferred.complete(false)
                        }
                    }

                    override fun onMessage(buffer: DataChannel.Buffer) {
                        if (buffer.binary) return
                        val bytes = ByteArray(buffer.data.remaining())
                        buffer.data.get(bytes)
                        when (val msg = WormholeProtocol.parseControl(String(bytes, Charsets.UTF_8))) {
                            WormholeControl.Accept -> receiverAcceptDeferred.complete(true)
                            WormholeControl.Decline -> receiverAcceptDeferred.complete(false)
                            is WormholeControl.Cancel -> {
                                cancelled.set(true)
                                receiverAcceptDeferred.complete(false)
                            }
                            else -> {}
                        }
                    }
                })

                val offer = pc.awaitCreateOffer()
                pc.awaitSetLocal(offer)

                val created = signaling.createRoom(
                    serverUrl = serverUrl,
                    senderId = deviceId,
                    senderName = senderName,
                    files = remoteFiles,
                    offerSdp = offer.description
                )
                activeServerUrl = serverUrl
                activeRoomCode = created.code
                activeHostToken = created.hostToken
                relayUsedHint = relayUsedHint || created.turnEnabled
                flushPendingLocalCandidates("sender")

                _sessionState.value = WormholeSessionState.Waiting(
                    code = created.code,
                    shareUrl = created.shareUrl,
                    expiresAtMs = created.expiresAtMs,
                    turnEnabled = relayUsedHint,
                    fileCount = snapshot.size,
                    totalBytes = totalBytes,
                    peerState = "Waiting for receiver…"
                )
                _statusBanner.value = "Wormhole ${WormholeProtocol.formatCode(created.code)} ready"

                // Poll for receiver's SDP answer and ICE candidates until DataChannel opens
                var lastId = 0L
                pollJob = launch(Dispatchers.IO) {
                    while (isActive && !cancelled.get() && !channelOpenDeferred.isCompleted) {
                        val poll = try {
                            signaling.pollSignals(serverUrl, created.code, "sender", created.hostToken, lastId)
                        } catch (_: Exception) {
                            null
                        }
                        if (poll != null) {
                            val ans = poll.answerSdp
                            if (!ans.isNullOrBlank() && remoteDescSet.compareAndSet(false, true)) {
                                try {
                                    pc.awaitSetRemote(SessionDescription(SessionDescription.Type.ANSWER, ans))
                                    flushPendingRemoteCandidates(pc)
                                    val cur = _sessionState.value
                                    if (cur is WormholeSessionState.Waiting) {
                                        _sessionState.value = cur.copy(peerState = "Receiver joined • negotiating P2P…")
                                    }
                                } catch (e: Exception) {
                                    if (!channelOpenDeferred.isCompleted) {
                                        channelOpenDeferred.completeExceptionally(e)
                                    }
                                }
                            }
                            poll.signals.forEach { sig ->
                                lastId = maxOf(lastId, sig.id)
                                if (sig.type == "candidate") {
                                    parseIceCandidate(sig.payload)?.let(::enqueueRemoteCandidate)
                                }
                            }
                        }
                        delay(950L)
                    }
                }

                // Wait up to 30 minutes for receiver to open the DataChannel
                withTimeoutOrNull(30 * 60 * 1000L) {
                    channelOpenDeferred.await()
                } ?: throw IllegalStateException("Wormhole code expired before a receiver joined")

                pollJob?.cancel()
                deleteRoomOnce()
                _sessionState.value = WormholeSessionState.Idle
                acquireLocks()

                // Send manifest & wait for receiver approval
                val peerLabel = "Wormhole Receiver"
                _activeTransfer.value = TransferProgress(
                    direction = TransferDirection.SENT,
                    peerName = peerLabel,
                    mode = ShareMode.WORMHOLE,
                    currentFileName = "Connected! Waiting for Accept…",
                    currentFileIndex = 1,
                    totalFiles = snapshot.size,
                    transferredBytes = 0L,
                    totalBytes = totalBytes,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.CONNECTING,
                    statusNote = "Ask receiver to tap ACCEPT"
                )

                val manifestJson = WormholeProtocol.encodeManifest(senderName, remoteFiles, totalBytes)
                var manifestSent = sendControl(dc, manifestJson)
                if (!manifestSent) {
                    delay(200L)
                    manifestSent = sendControl(dc, manifestJson)
                }
                if (!manifestSent) {
                    throw IllegalStateException("Connected, but failed to send file list over DataChannel")
                }
                val accepted = withTimeoutOrNull(90_000L) { receiverAcceptDeferred.await() } ?: false
                if (!accepted || cancelled.get()) {
                    sendControl(dc, WormholeProtocol.encodeCancel("Transfer declined or cancelled"))
                    _activeTransfer.value = _activeTransfer.value?.copy(
                        status = if (cancelled.get()) TransferStatus.CANCELLED else TransferStatus.FAILED,
                        errorMessage = if (cancelled.get()) null else "Receiver declined transfer"
                    )
                    closeSession(clearOverlay = false, cancelJob = false)
                    return@launch
                }

                streamFilesOverDataChannel(dc, snapshot, totalBytes, peerLabel, relayUsedHint)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Wormhole failed"
                _sessionState.value = WormholeSessionState.Error(msg)
                if (_activeTransfer.value != null) {
                    _activeTransfer.value = _activeTransfer.value?.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = msg
                    )
                }
                closeSession(clearOverlay = _activeTransfer.value == null, cancelJob = false)
            }
        }
    }

    private suspend fun streamFilesOverDataChannel(
        dc: DataChannel,
        files: List<SharedFileItem>,
        totalBytes: Long,
        peerLabel: String,
        turnHint: Boolean
    ) {
        val tracker = EmaSpeedTracker()
        tracker.reset(0L)
        val speedHistory = ArrayDeque<Float>()
        val sentRecords = mutableListOf<TransferHistoryRecord>()
        val chunkBuf = ByteArray(WormholeProtocol.CHUNK_SIZE_BYTES)
        var totalSent = 0L
        var lastUiMs = 0L

        try {
            _activeTransfer.value = TransferProgress(
                direction = TransferDirection.SENT,
                peerName = peerLabel,
                mode = ShareMode.WORMHOLE,
                currentFileName = files.first().name,
                currentFileIndex = 1,
                totalFiles = files.size,
                transferredBytes = 0L,
                totalBytes = totalBytes.coerceAtLeast(1L),
                speedBytesPerSec = 0L,
                status = TransferStatus.ACTIVE,
                statusNote = if (turnHint) "Encrypted WebRTC • TURN-ready" else "Encrypted WebRTC • Direct P2P"
            )
            files.forEachIndexed { idx, item ->
                if (cancelled.get()) throw CancellationException("Cancelled")
                val info = RemoteFileInfo(idx, item.name, item.sizeBytes, item.mimeType)
                if (!sendControl(dc, WormholeProtocol.encodeFileStart(info))) {
                    throw IllegalStateException("Wormhole connection closed")
                }

                val crc = CRC32()
                var fileSent = 0L
                val input = context.contentResolver.openInputStream(item.uri)
                    ?: throw IllegalStateException("Cannot read ${item.name}")
                input.use { raw ->
                    BufferedInputStream(raw, 256 * 1024).use { bis ->
                        while (true) {
                            if (cancelled.get()) throw CancellationException("Cancelled")
                            if (dc.state() != DataChannel.State.OPEN || networkReconnecting.get()) {
                                val recovered = waitForChannelRecovery(dc)
                                if (!recovered) {
                                    throw IllegalStateException("Connection lost after network switch — please resend")
                                }
                            }
                            // Flow control: pause briefly when SCTP send buffer hits 4 MB
                            while (dc.bufferedAmount() > WormholeProtocol.MAX_BUFFERED_BYTES && !cancelled.get()) {
                                if (dc.state() != DataChannel.State.OPEN) {
                                    val recovered = waitForChannelRecovery(dc)
                                    if (!recovered) {
                                        throw IllegalStateException("Connection lost after network switch — please resend")
                                    }
                                }
                                delay(12L)
                            }
                            val read = bis.read(chunkBuf)
                            if (read <= 0) break
                            crc.update(chunkBuf, 0, read)
                            val payload = if (read == chunkBuf.size) chunkBuf.copyOf() else chunkBuf.copyOf(read)
                            val ok = dc.send(DataChannel.Buffer(ByteBuffer.wrap(payload), true))
                            if (!ok) throw IllegalStateException("Failed to enqueue encrypted chunk")
                            fileSent += read
                            totalSent += read

                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastUiMs >= 160L) {
                                lastUiMs = nowMs
                                val bps = tracker.update(totalSent)
                                val mbps = (bps * 8f) / 1_000_000f
                                speedHistory.addLast(mbps)
                                if (speedHistory.size > 36) speedHistory.removeFirst()
                                _activeTransfer.value = TransferProgress(
                                    direction = TransferDirection.SENT,
                                    peerName = peerLabel,
                                    mode = ShareMode.WORMHOLE,
                                    currentFileName = item.name,
                                    currentFileIndex = idx + 1,
                                    totalFiles = files.size,
                                    transferredBytes = totalSent,
                                    totalBytes = totalBytes.coerceAtLeast(totalSent),
                                    speedBytesPerSec = bps,
                                    speedHistoryMbps = speedHistory.toList(),
                                    status = TransferStatus.ACTIVE,
                                    statusNote = if (turnHint) "Encrypted WebRTC • TURN-ready" else "Encrypted WebRTC • Direct P2P"
                                )
                            }
                        }
                    }
                }

                sendControl(dc, WormholeProtocol.encodeFileEnd(idx, fileSent, WormholeProtocol.unsignedCrc32(crc)))
                val record = TransferHistoryRecord(
                    fileName = item.name,
                    sizeBytes = fileSent,
                    mimeType = item.mimeType,
                    peerName = peerLabel,
                    direction = TransferDirection.SENT,
                    mode = ShareMode.WORMHOLE,
                    status = TransferStatus.COMPLETED,
                    localUriString = item.uriString
                )
                sentRecords.add(record)
                onHistoryAdded(record)
            }

            sendControl(dc, WormholeProtocol.encodeDone())
            // Give SCTP queue a brief moment to drain the final frames before closing
            val drainStart = System.currentTimeMillis()
            while (dc.bufferedAmount() > 0L && System.currentTimeMillis() - drainStart < 8_000L && !cancelled.get()) {
                delay(40L)
            }
            _activeTransfer.value = TransferProgress(
                direction = TransferDirection.SENT,
                peerName = peerLabel,
                mode = ShareMode.WORMHOLE,
                currentFileName = "${files.size} file${if (files.size == 1) "" else "s"} sent",
                currentFileIndex = files.size,
                totalFiles = files.size,
                transferredBytes = totalSent,
                totalBytes = totalBytes.coerceAtLeast(totalSent),
                speedBytesPerSec = tracker.current(),
                speedHistoryMbps = speedHistory.toList(),
                status = TransferStatus.COMPLETED,
                verified = true,
                statusNote = "Direct encrypted P2P • Zero cloud storage",
                completedFiles = sentRecords.toList()
            )
            delay(400L)
            closeSession(clearOverlay = false, cancelJob = false)
        } catch (e: CancellationException) {
            sendControl(dc, WormholeProtocol.encodeCancel("Sender cancelled"))
            _activeTransfer.value = _activeTransfer.value?.copy(status = TransferStatus.CANCELLED)
            closeSession(clearOverlay = false, cancelJob = false)
        }
    }

    /**
     * Receiver flow: joins a remote 6-digit Wormhole via share link / QR / code and streams files
     * straight into `Downloads/SenseiShare` with live CRC32 verification.
     */
    fun joinAndReceive(target: WormholeTarget) {
        if (target.isInstant) {
            joinInstantAndReceive(target.code)
            return
        }
        val targetServerUrl = target.serverUrl ?: return
        closeSession(clearOverlay = true)
        instantMode = false
        instantTxTopic = null
        cancelled.set(false)
        isRoomDeleted.set(true) // Receiver never deletes host room
        remoteDescSet.set(false)
        activeServerUrl = targetServerUrl
        activeRoomCode = target.code
        activeHostToken = null

        _activeTransfer.value = TransferProgress(
            direction = TransferDirection.RECEIVED,
            peerName = "Wormhole ${WormholeProtocol.formatCode(target.code)}",
            mode = ShareMode.WORMHOLE,
            currentFileName = "Looking up Wormhole…",
            currentFileIndex = 1,
            totalFiles = 1,
            transferredBytes = 0L,
            totalBytes = 0L,
            speedBytesPerSec = 0L,
            status = TransferStatus.CONNECTING,
            statusNote = "Connecting to signaling server…"
        )

        val frameChannel = Channel<IncomingFrame>(capacity = 128)
        val openDeferred = CompletableDeferred<DataChannel>()
        val decisionDeferred = CompletableDeferred<Boolean>()
        acceptDecision = decisionDeferred

        sessionJob = scope.launch(Dispatchers.IO) {
            try {
                val room = signaling.getRoom(targetServerUrl, target.code)
                val pcFactory = ensureFactory()
                val rtcConfig = PeerConnection.RTCConfiguration(toWebRtcIceServers(room.iceServers)).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                }

                val pc = pcFactory.createPeerConnection(
                    rtcConfig,
                    baseObserver(
                        role = "receiver",
                        onDataChannelOpened = { channel ->
                            dataChannel = channel
                            channel.registerObserver(object : DataChannel.Observer {
                                override fun onBufferedAmountChange(previousAmount: Long) {}
                                override fun onStateChange() {
                                    if (channel.state() == DataChannel.State.OPEN && !openDeferred.isCompleted) {
                                        openDeferred.complete(channel)
                                    } else if (channel.state() == DataChannel.State.CLOSED) {
                                        frameChannel.close()
                                    }
                                }

                                override fun onMessage(buffer: DataChannel.Buffer) {
                                    val copy = ByteArray(buffer.data.remaining())
                                    buffer.data.get(copy)
                                    val frame = if (buffer.binary) {
                                        IncomingFrame.Binary(copy)
                                    } else {
                                        IncomingFrame.Text(String(copy, Charsets.UTF_8))
                                    }
                                    try {
                                        runBlocking { frameChannel.send(frame) }
                                    } catch (_: Exception) {
                                    }
                                }
                            })
                            if (channel.state() == DataChannel.State.OPEN && !openDeferred.isCompleted) {
                                openDeferred.complete(channel)
                            }
                        },
                        onStateText = { note ->
                            val cur = _activeTransfer.value
                            if (cur != null && cur.status == TransferStatus.CONNECTING) {
                                _activeTransfer.value = cur.copy(statusNote = note)
                            }
                        },
                        onConnectionFailed = {
                            frameChannel.close()
                            if (!cancelled.get() && !openDeferred.isCompleted) {
                                openDeferred.completeExceptionally(
                                    IllegalStateException("Direct P2P failed (strict carrier NAT). Enable TURN on the Worker or share on Wi-Fi.")
                                )
                            }
                        }
                    )
                ) ?: throw IllegalStateException("Could not create WebRTC PeerConnection")
                peerConnection = pc

                pc.awaitSetRemote(SessionDescription(SessionDescription.Type.OFFER, room.offerSdp))
                remoteDescSet.set(true)
                flushPendingRemoteCandidates(pc)

                val answer = pc.awaitCreateAnswer()
                pc.awaitSetLocal(answer)
                signaling.postAnswer(targetServerUrl, target.code, answer.description)
                flushPendingLocalCandidates("receiver")

                var lastId = 0L
                pollJob = launch(Dispatchers.IO) {
                    while (isActive && !cancelled.get() && !openDeferred.isCompleted) {
                        val poll = try {
                            signaling.pollSignals(targetServerUrl, target.code, "receiver", null, lastId)
                        } catch (_: Exception) {
                            null
                        }
                        poll?.signals?.forEach { sig ->
                            lastId = maxOf(lastId, sig.id)
                            if (sig.type == "candidate") {
                                parseIceCandidate(sig.payload)?.let(::enqueueRemoteCandidate)
                            }
                        }
                        delay(950L)
                    }
                }

                val dc = withTimeoutOrNull(45_000L) { openDeferred.await() }
                    ?: throw IllegalStateException("Timed out opening P2P tunnel (check sender is still open)")
                pollJob?.cancel()
                acquireLocks()

                receiveFilesFromChannel(
                    dc = dc,
                    frameChannel = frameChannel,
                    room = room,
                    decisionDeferred = decisionDeferred
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _incomingRequest.value = null
                _activeTransfer.value = TransferProgress(
                    direction = TransferDirection.RECEIVED,
                    peerName = "Wormhole ${WormholeProtocol.formatCode(target.code)}",
                    mode = ShareMode.WORMHOLE,
                    currentFileName = "Could not connect",
                    currentFileIndex = 1,
                    totalFiles = 1,
                    transferredBytes = 0L,
                    totalBytes = 0L,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.FAILED,
                    errorMessage = e.message ?: "Wormhole connection failed"
                )
                closeSession(clearOverlay = false, cancelJob = false)
            }
        }
    }

    fun respondToIncomingRequest(accept: Boolean) {
        _incomingRequest.value = null
        acceptDecision?.complete(accept)
    }

    private suspend fun receiveFilesFromChannel(
        dc: DataChannel,
        frameChannel: Channel<IncomingFrame>,
        room: WormholeRoomDetails,
        decisionDeferred: CompletableDeferred<Boolean>
    ) {
        var senderName = room.senderName
        var totalFiles = room.files.size.coerceAtLeast(1)
        var totalBytes = room.totalBytes
        var receivedTotal = 0L
        var completedFiles = 0
        var allVerified = true

        var activeHandle: NetworkUtils.SavedFileHandle? = null
        var activeOut: BufferedOutputStream? = null
        var activeFileName = ""
        var activeFileMime = "application/octet-stream"
        var activeFileBytes = 0L
        var activeCrc = CRC32()
        var lastUiMs = 0L
        val tracker = EmaSpeedTracker()
        val speedHistory = ArrayDeque<Float>()
        val receivedRecords = mutableListOf<TransferHistoryRecord>()

        fun closeCurrentFile(success: Boolean) {
            try { activeOut?.flush() } catch (_: Exception) {}
            try { activeOut?.close() } catch (_: Exception) {}
            activeOut = null
            try { activeHandle?.onFinalize(success) } catch (_: Exception) {}
            if (success && activeHandle != null) {
                val savedUri = activeHandle?.uri?.toString()
                val record = TransferHistoryRecord(
                    fileName = activeHandle?.displayName ?: activeFileName,
                    sizeBytes = activeFileBytes,
                    mimeType = activeFileMime,
                    peerName = senderName,
                    direction = TransferDirection.RECEIVED,
                    mode = ShareMode.WORMHOLE,
                    status = TransferStatus.COMPLETED,
                    localUriString = savedUri
                )
                receivedRecords.add(record)
                onHistoryAdded(record)
            }
            activeHandle = null
        }

        try {
            // Wait for manifest frame first (usually arrives immediately after DataChannel opens)
            var accepted = false
            for (frame in frameChannel) {
                if (cancelled.get()) throw CancellationException("Cancelled")
                when (frame) {
                    is IncomingFrame.Text -> {
                        when (val ctrl = WormholeProtocol.parseControl(frame.value)) {
                            is WormholeControl.Manifest -> {
                                senderName = ctrl.senderName
                                totalFiles = ctrl.files.size.coerceAtLeast(1)
                                totalBytes = ctrl.totalBytes
                                val curSettings = settingsProvider()
                                val isBlocked = curSettings.blockedPeerNames.any { it.equals(senderName, ignoreCase = true) }
                                val isTrusted = curSettings.trustedPeerNames.any { it.equals(senderName, ignoreCase = true) }
                                accepted = when {
                                    isBlocked -> false
                                    isTrusted -> {
                                        _statusBanner.value = "Auto-accepted from trusted device $senderName"
                                        true
                                    }
                                    else -> {
                                        _incomingRequest.value = IncomingTransferRequest(
                                            requestId = UUID.randomUUID().toString(),
                                            senderName = senderName,
                                            senderIp = "Wormhole P2P",
                                            files = ctrl.files,
                                            totalBytes = totalBytes
                                        )
                                        decisionDeferred.await()
                                    }
                                }
                                if (!accepted || cancelled.get()) {
                                    sendControl(dc, WormholeProtocol.encodeDecline())
                                    _activeTransfer.value = _activeTransfer.value?.copy(
                                        status = TransferStatus.CANCELLED,
                                        errorMessage = null
                                    )
                                    closeSession(clearOverlay = false, cancelJob = false)
                                    return
                                }
                                tracker.reset(0L)
                                sendControl(dc, WormholeProtocol.encodeAccept())
                                _activeTransfer.value = TransferProgress(
                                    direction = TransferDirection.RECEIVED,
                                    peerName = senderName,
                                    mode = ShareMode.WORMHOLE,
                                    currentFileName = "Starting encrypted stream…",
                                    currentFileIndex = 1,
                                    totalFiles = totalFiles,
                                    transferredBytes = 0L,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = 0L,
                                    status = TransferStatus.ACTIVE,
                                    statusNote = if (room.turnEnabled) "Encrypted WebRTC • TURN-ready" else "Encrypted WebRTC • Direct P2P"
                                )
                            }

                            is WormholeControl.FileStart -> {
                                if (!accepted) continue
                                closeCurrentFile(success = false)
                                activeFileName = ctrl.name
                                activeFileMime = ctrl.mimeType
                                activeFileBytes = 0L
                                activeCrc = CRC32()
                                val handle = NetworkUtils.createDownloadHandle(context, ctrl.name, ctrl.mimeType)
                                    ?: throw IllegalStateException("Could not save ${ctrl.name} to Downloads")
                                activeHandle = handle
                                activeOut = BufferedOutputStream(handle.outputStream, 256 * 1024)
                            }

                            is WormholeControl.FileEnd -> {
                                val localCrc = WormholeProtocol.unsignedCrc32(activeCrc)
                                val ok = localCrc == ctrl.crc32Unsigned
                                if (!ok) allVerified = false
                                closeCurrentFile(success = true)
                                completedFiles++
                                _activeTransfer.value = TransferProgress(
                                    direction = TransferDirection.RECEIVED,
                                    peerName = senderName,
                                    mode = ShareMode.WORMHOLE,
                                    currentFileName = activeFileName,
                                    currentFileIndex = completedFiles.coerceAtMost(totalFiles),
                                    totalFiles = totalFiles,
                                    transferredBytes = receivedTotal,
                                    totalBytes = totalBytes.coerceAtLeast(receivedTotal),
                                    speedBytesPerSec = tracker.current(),
                                    speedHistoryMbps = speedHistory.toList(),
                                    status = TransferStatus.ACTIVE,
                                    statusNote = if (ok) "Verified ${activeFileName.take(18)}" else "Checksum warning"
                                )
                            }

                            WormholeControl.Done -> {
                                closeCurrentFile(success = true)
                                _activeTransfer.value = TransferProgress(
                                    direction = TransferDirection.RECEIVED,
                                    peerName = senderName,
                                    mode = ShareMode.WORMHOLE,
                                    currentFileName = "$completedFiles file${if (completedFiles == 1) "" else "s"} saved",
                                    currentFileIndex = completedFiles.coerceAtLeast(1),
                                    totalFiles = totalFiles,
                                    transferredBytes = receivedTotal,
                                    totalBytes = totalBytes.coerceAtLeast(receivedTotal),
                                    speedBytesPerSec = tracker.current(),
                                    speedHistoryMbps = speedHistory.toList(),
                                    status = TransferStatus.COMPLETED,
                                    verified = allVerified,
                                    statusNote = if (allVerified) "Saved to Downloads/SenseiShare • CRC32 OK" else "Saved with checksum warning",
                                    completedFiles = receivedRecords.toList()
                                )
                                closeSession(clearOverlay = false, cancelJob = false)
                                return
                            }

                            is WormholeControl.Cancel -> {
                                closeCurrentFile(success = false)
                                _activeTransfer.value = _activeTransfer.value?.copy(
                                    status = TransferStatus.FAILED,
                                    errorMessage = ctrl.reason
                                )
                                closeSession(clearOverlay = false, cancelJob = false)
                                return
                            }

                            else -> {}
                        }
                    }

                    is IncomingFrame.Binary -> {
                        val out = activeOut ?: continue
                        out.write(frame.bytes)
                        activeCrc.update(frame.bytes)
                        activeFileBytes += frame.bytes.size
                        receivedTotal += frame.bytes.size

                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastUiMs >= 160L) {
                            lastUiMs = nowMs
                            val bps = tracker.update(receivedTotal)
                            val mbps = (bps * 8f) / 1_000_000f
                            speedHistory.addLast(mbps)
                            if (speedHistory.size > 36) speedHistory.removeFirst()
                            _activeTransfer.value = TransferProgress(
                                direction = TransferDirection.RECEIVED,
                                peerName = senderName,
                                mode = ShareMode.WORMHOLE,
                                currentFileName = activeFileName,
                                currentFileIndex = (completedFiles + 1).coerceAtMost(totalFiles),
                                totalFiles = totalFiles,
                                transferredBytes = receivedTotal,
                                totalBytes = totalBytes.coerceAtLeast(receivedTotal),
                                speedBytesPerSec = bps,
                                speedHistoryMbps = speedHistory.toList(),
                                status = TransferStatus.ACTIVE,
                                statusNote = if (room.turnEnabled) "Encrypted WebRTC • TURN-ready" else "Encrypted WebRTC • Direct P2P"
                            )
                        }
                    }
                }
            }
            if (!cancelled.get()) {
                closeCurrentFile(success = false)
                throw IllegalStateException("Sender disconnected before transfer completed")
            }
        } catch (e: CancellationException) {
            closeCurrentFile(success = false)
            sendControl(dc, WormholeProtocol.encodeCancel("Receiver cancelled"))
            _activeTransfer.value = _activeTransfer.value?.copy(status = TransferStatus.CANCELLED)
            closeSession(clearOverlay = false, cancelJob = false)
        } catch (e: Exception) {
            closeCurrentFile(success = false)
            throw e
        }
    }

    fun cancelActiveTransfer() {
        cancelled.set(true)
        acceptDecision?.complete(false)
        sendControl(dataChannel, WormholeProtocol.encodeCancel("Cancelled"))
        _incomingRequest.value = null
        val cur = _activeTransfer.value
        if (cur != null && (cur.status == TransferStatus.ACTIVE || cur.status == TransferStatus.CONNECTING)) {
            _activeTransfer.value = cur.copy(status = TransferStatus.CANCELLED)
        }
        closeSession(clearOverlay = false)
    }

    fun keepAliveInBackground() {
        val transfer = _activeTransfer.value
        val waiting = _sessionState.value as? WormholeSessionState.Waiting
        TransferForegroundService.onCancelAction = {
            if (_activeTransfer.value != null) cancelActiveTransfer() else closeSession(clearOverlay = false)
        }
        when {
            transfer != null && (transfer.status == TransferStatus.ACTIVE || transfer.status == TransferStatus.CONNECTING) -> {
                TransferForegroundService.startOrUpdate(context, transfer, force = true)
            }
            waiting != null -> {
                TransferForegroundService.startWormholeWaiting(
                    context = context,
                    code = waiting.code,
                    peerStatus = waiting.peerState
                )
            }
        }
    }

    fun closeSession(clearOverlay: Boolean = true, cancelJob: Boolean = true) {
        val hadActiveTransfer = _activeTransfer.value?.let {
            it.status == TransferStatus.ACTIVE || it.status == TransferStatus.CONNECTING
        } ?: false
        cancelled.set(true)
        pollJob?.cancel()
        pollJob = null
        val jobToCancel = sessionJob
        sessionJob = null
        if (cancelJob && jobToCancel != null) {
            jobToCancel.cancel()
        }
        mqttClient.close()
        instantTxReady.set(false)
        instantTxTopic = null
        instantMode = false
        iceGatheringDone?.complete(Unit)
        iceGatheringDone = null
        deleteRoomOnce()
        try { dataChannel?.unregisterObserver() } catch (_: Exception) {}
        try { dataChannel?.close() } catch (_: Exception) {}
        try { dataChannel?.dispose() } catch (_: Exception) {}
        dataChannel = null
        try { peerConnection?.close() } catch (_: Exception) {}
        try { peerConnection?.dispose() } catch (_: Exception) {}
        peerConnection = null
        activeRoomCode = null
        activeHostToken = null
        activeServerUrl = null
        remoteDescSet.set(false)
        synchronized(pendingRemoteCandidates) { pendingRemoteCandidates.clear() }
        synchronized(pendingLocalCandidates) { pendingLocalCandidates.clear() }
        _incomingRequest.value = null
        if (_sessionState.value !is WormholeSessionState.Error) {
            _sessionState.value = WormholeSessionState.Idle
        }
        if (!hadActiveTransfer) {
            TransferForegroundService.stop(context)
        }
        if (clearOverlay) {
            _activeTransfer.value = null
        }
        releaseLocks()
    }

    /**
     * Zero-setup sender flow: opens a fresh 6-digit encrypted room simultaneously on
     * BOTH built-in TLS MQTT-WSS brokers (`broker.emqx.io` + `broker.hivemq.com`).
     * Buffers ICE candidates safely and embeds gathered host+STUN candidates directly in the offer SDP.
     */
    private fun startInstantSending(files: List<SharedFileItem>) {
        closeSession(clearOverlay = true)
        cancelled.set(false)
        isRoomDeleted.set(true)
        remoteDescSet.set(false)
        instantMode = true
        instantTxReady.set(false)

        val code = (100000 + java.security.SecureRandom().nextInt(900000)).toString()
        val topicBase = MqttSignalCodec.deriveTopicBase(code)
        val senderTopic = "$topicBase/s"
        val receiverTopic = "$topicBase/r"
        activeRoomCode = code
        instantTxTopic = receiverTopic

        val snapshot = files.toList()
        val remoteFiles = snapshot.mapIndexed { idx, item ->
            RemoteFileInfo(idx, item.name, item.sizeBytes, item.mimeType)
        }
        val totalBytes = snapshot.sumOf { it.sizeBytes }
        val senderName = settingsProvider().deviceName.ifBlank { "Sensei Device" }
        val expiresAt = System.currentTimeMillis() + 30 * 60_000L

        _sessionState.value = WormholeSessionState.Creating("Gathering network route & opening Wormhole…")

        sessionJob = scope.launch(Dispatchers.IO) {
            try {
                val pcFactory = ensureFactory()
                val rtcConfig = PeerConnection.RTCConfiguration(
                    toWebRtcIceServers(WormholeProtocol.DEFAULT_STUN_SERVERS)
                ).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                }

                val channelOpenDeferred = CompletableDeferred<Unit>()
                val receiverAcceptDeferred = CompletableDeferred<Boolean>()
                acceptDecision = receiverAcceptDeferred
                var activeRxId: String? = null
                val gatheredDeferred = CompletableDeferred<Unit>()
                iceGatheringDone = gatheredDeferred

                val pc = pcFactory.createPeerConnection(
                    rtcConfig,
                    baseObserver(
                        role = "sender",
                        onStateText = { note ->
                            val cur = _sessionState.value
                            if (cur is WormholeSessionState.Waiting) {
                                _sessionState.value = cur.copy(peerState = note)
                            }
                        },
                        onConnectionFailed = {
                            if (!cancelled.get() && !channelOpenDeferred.isCompleted) {
                                channelOpenDeferred.completeExceptionally(
                                    IllegalStateException("Direct P2P blocked by mobile carrier NAT (CGNAT). Try Wi-Fi ↔ Wi-Fi, Hotspot, or add a TURN server in Settings.")
                                )
                            }
                        }
                    )
                ) ?: throw IllegalStateException("Could not create WebRTC PeerConnection")
                peerConnection = pc

                val dc = pc.createDataChannel(
                    WormholeProtocol.DATA_CHANNEL_LABEL,
                    DataChannel.Init().apply { ordered = true }
                )
                dataChannel = dc
                dc.registerObserver(object : DataChannel.Observer {
                    override fun onBufferedAmountChange(previousAmount: Long) {}
                    override fun onStateChange() {
                        if (dc.state() == DataChannel.State.OPEN && !channelOpenDeferred.isCompleted) {
                            channelOpenDeferred.complete(Unit)
                        } else if (dc.state() == DataChannel.State.CLOSED && !receiverAcceptDeferred.isCompleted) {
                            receiverAcceptDeferred.complete(false)
                        }
                    }

                    override fun onMessage(buffer: DataChannel.Buffer) {
                        if (buffer.binary) return
                        val bytes = ByteArray(buffer.data.remaining())
                        buffer.data.get(bytes)
                        when (WormholeProtocol.parseControl(String(bytes, Charsets.UTF_8))) {
                            WormholeControl.Accept -> receiverAcceptDeferred.complete(true)
                            WormholeControl.Decline -> receiverAcceptDeferred.complete(false)
                            is WormholeControl.Cancel -> {
                                cancelled.set(true)
                                receiverAcceptDeferred.complete(false)
                            }
                            else -> {}
                        }
                    }
                })

                val offer = pc.awaitCreateOffer()
                pc.awaitSetLocal(offer)
                // Wait up to 2.5s so host + STUN srflx candidates embed straight inside the SDP offer
                withTimeoutOrNull(2_500L) { gatheredDeferred.await() }
                val fullOfferSdp = pc.localDescription?.description?.takeIf { it.isNotBlank() } ?: offer.description

                val liveBrokers = mqttClient.connectAndSubscribe(
                    code = code,
                    subTopic = senderTopic,
                    onEncryptedMessage = { _, plaintext ->
                        try {
                            val obj = JSONObject(plaintext)
                            when (obj.optString("t")) {
                                "join" -> {
                                    val rxId = obj.optString("rxId").takeIf { it.isNotBlank() } ?: return@connectAndSubscribe
                                    if (activeRxId == null || activeRxId == rxId) {
                                        activeRxId = rxId
                                        val offerMsg = JSONObject().apply {
                                            put("t", "offer")
                                            put("rxId", rxId)
                                            put("senderName", senderName)
                                            put("fileCount", snapshot.size)
                                            put("totalBytes", totalBytes)
                                            put("sdp", pc.localDescription?.description ?: fullOfferSdp)
                                        }.toString()
                                        scope.launch(Dispatchers.IO) {
                                            mqttClient.publishEncrypted(code, receiverTopic, offerMsg)
                                            instantTxReady.set(true)
                                            flushPendingLocalCandidates("sender")
                                        }
                                        val cur = _sessionState.value
                                        if (cur is WormholeSessionState.Waiting) {
                                            _sessionState.value = cur.copy(peerState = "Receiver joined • opening P2P tunnel…")
                                        }
                                    }
                                }
                                "answer" -> {
                                    val sdp = obj.optString("sdp").takeIf { it.isNotBlank() } ?: return@connectAndSubscribe
                                    if (remoteDescSet.compareAndSet(false, true)) {
                                        scope.launch(Dispatchers.IO) {
                                            try {
                                                pc.awaitSetRemote(SessionDescription(SessionDescription.Type.ANSWER, sdp))
                                                flushPendingRemoteCandidates(pc)
                                                val cur = _sessionState.value
                                                if (cur is WormholeSessionState.Waiting) {
                                                    _sessionState.value = cur.copy(peerState = "Answer received • linking devices…")
                                                }
                                            } catch (e: Exception) {
                                                if (!channelOpenDeferred.isCompleted) {
                                                    channelOpenDeferred.completeExceptionally(e)
                                                }
                                            }
                                        }
                                    }
                                }
                                "ice" -> {
                                    if (obj.optString("role") == "receiver") {
                                        val cand = obj.optString("candidate").takeIf { it.isNotBlank() } ?: return@connectAndSubscribe
                                        enqueueRemoteCandidate(
                                            IceCandidate(obj.optString("sdpMid", ""), obj.optInt("sdpMLineIndex", 0), cand)
                                        )
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }
                    },
                    onAllDisconnected = { reason ->
                        if (!cancelled.get() && !channelOpenDeferred.isCompleted) {
                            channelOpenDeferred.completeExceptionally(IllegalStateException("Signaling dropped: $reason"))
                        }
                    }
                )

                val shareUrl = WormholeProtocol.buildInstantShareUrl(code)
                _sessionState.value = WormholeSessionState.Waiting(
                    code = code,
                    shareUrl = shareUrl,
                    expiresAtMs = expiresAt,
                    turnEnabled = false,
                    fileCount = snapshot.size,
                    totalBytes = totalBytes,
                    peerState = "Ready ($liveBrokers/2 brokers) • Waiting for receiver…"
                )
                _statusBanner.value = "Wormhole ${WormholeProtocol.formatCode(code)} ready!"

                withTimeoutOrNull(30 * 60_000L) { channelOpenDeferred.await() }
                    ?: throw IllegalStateException("Wormhole code expired before a receiver joined")

                mqttClient.close()
                _sessionState.value = WormholeSessionState.Idle
                acquireLocks()

                val peerLabel = "Wormhole Receiver"
                _activeTransfer.value = TransferProgress(
                    direction = TransferDirection.SENT,
                    peerName = peerLabel,
                    mode = ShareMode.WORMHOLE,
                    currentFileName = "Waiting for receiver to accept…",
                    currentFileIndex = 1,
                    totalFiles = snapshot.size,
                    transferredBytes = 0L,
                    totalBytes = totalBytes,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.CONNECTING,
                    statusNote = "Encrypted WebRTC • Instant P2P"
                )

                sendControl(dc, WormholeProtocol.encodeManifest(senderName, remoteFiles, totalBytes))
                val accepted = withTimeoutOrNull(90_000L) { receiverAcceptDeferred.await() } ?: false
                if (!accepted || cancelled.get()) {
                    sendControl(dc, WormholeProtocol.encodeCancel("Transfer declined or cancelled"))
                    _activeTransfer.value = _activeTransfer.value?.copy(
                        status = if (cancelled.get()) TransferStatus.CANCELLED else TransferStatus.FAILED,
                        errorMessage = if (cancelled.get()) null else "Receiver declined transfer"
                    )
                    closeSession(clearOverlay = false, cancelJob = false)
                    return@launch
                }

                streamFilesOverDataChannel(dc, snapshot, totalBytes, peerLabel, turnHint = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Wormhole failed"
                _sessionState.value = WormholeSessionState.Error(msg)
                if (_activeTransfer.value != null) {
                    _activeTransfer.value = _activeTransfer.value?.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = msg
                    )
                }
                closeSession(clearOverlay = _activeTransfer.value == null, cancelJob = false)
            }
        }
    }

    /**
     * Zero-setup receiver flow: joins any 6-digit Wormhole code across BOTH built-in
     * encrypted MQTT-WSS brokers simultaneously and embeds ICE candidates in the answer SDP.
     */
    private fun joinInstantAndReceive(code: String) {
        closeSession(clearOverlay = true)
        cancelled.set(false)
        isRoomDeleted.set(true)
        remoteDescSet.set(false)
        instantMode = true
        instantTxReady.set(false)
        activeRoomCode = code
        activeServerUrl = null
        activeHostToken = null

        val topicBase = MqttSignalCodec.deriveTopicBase(code)
        val senderTopic = "$topicBase/s"
        val receiverTopic = "$topicBase/r"
        instantTxTopic = senderTopic
        val rxId = UUID.randomUUID().toString().replace("-", "").take(10)

        _activeTransfer.value = TransferProgress(
            direction = TransferDirection.RECEIVED,
            peerName = "Wormhole ${WormholeProtocol.formatCode(code)}",
            mode = ShareMode.WORMHOLE,
            currentFileName = "Connecting to sender…",
            currentFileIndex = 1,
            totalFiles = 1,
            transferredBytes = 0L,
            totalBytes = 0L,
            speedBytesPerSec = 0L,
            status = TransferStatus.CONNECTING,
            statusNote = "1/4 Connecting to signaling brokers…"
        )

        val frameChannel = Channel<IncomingFrame>(capacity = 128)
        val openDeferred = CompletableDeferred<DataChannel>()
        val decisionDeferred = CompletableDeferred<Boolean>()
        val offerDeferred = CompletableDeferred<JSONObject>()
        acceptDecision = decisionDeferred

        sessionJob = scope.launch(Dispatchers.IO) {
            try {
                val liveBrokers = mqttClient.connectAndSubscribe(
                    code = code,
                    subTopic = receiverTopic,
                    onEncryptedMessage = { _, plaintext ->
                        try {
                            val obj = JSONObject(plaintext)
                            when (obj.optString("t")) {
                                "offer" -> {
                                    if (!offerDeferred.isCompleted &&
                                        (obj.optString("rxId").isBlank() || obj.optString("rxId") == rxId)
                                    ) {
                                        offerDeferred.complete(obj)
                                    }
                                }
                                "ice" -> {
                                    if (obj.optString("role") == "sender") {
                                        val cand = obj.optString("candidate").takeIf { it.isNotBlank() } ?: return@connectAndSubscribe
                                        enqueueRemoteCandidate(
                                            IceCandidate(obj.optString("sdpMid", ""), obj.optInt("sdpMLineIndex", 0), cand)
                                        )
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }
                    },
                    onAllDisconnected = { reason ->
                        if (!cancelled.get() && !openDeferred.isCompleted) {
                            frameChannel.close()
                            openDeferred.completeExceptionally(IllegalStateException("Signaling dropped: $reason"))
                        }
                    }
                )

                _activeTransfer.value = _activeTransfer.value?.copy(
                    statusNote = "2/4 Brokers ready ($liveBrokers/2) • Calling sender…"
                )

                val joinMsg = JSONObject().apply {
                    put("t", "join")
                    put("rxId", rxId)
                }.toString()
                pollJob = launch(Dispatchers.IO) {
                    repeat(8) {
                        if (offerDeferred.isCompleted || cancelled.get()) return@launch
                        mqttClient.publishEncrypted(code, senderTopic, joinMsg)
                        delay(2_200L)
                    }
                }

                val offerObj = withTimeoutOrNull(20_000L) { offerDeferred.await() }
                    ?: throw IllegalStateException("Sender not reached for code ${WormholeProtocol.formatCode(code)}. Keep sender's Wormhole screen open and check internet.")
                pollJob?.cancel()

                _activeTransfer.value = _activeTransfer.value?.copy(
                    statusNote = "3/4 Sender found • gathering P2P route…"
                )

                val offerSdp = offerObj.getString("sdp")
                val senderName = offerObj.optString("senderName", "Sensei Peer")
                val totalBytes = offerObj.optLong("totalBytes", 0L)
                val fileCount = offerObj.optInt("fileCount", 1).coerceAtLeast(1)

                val pcFactory = ensureFactory()
                val rtcConfig = PeerConnection.RTCConfiguration(
                    toWebRtcIceServers(WormholeProtocol.DEFAULT_STUN_SERVERS)
                ).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                }

                val gatheredDeferred = CompletableDeferred<Unit>()
                iceGatheringDone = gatheredDeferred

                val pc = pcFactory.createPeerConnection(
                    rtcConfig,
                    baseObserver(
                        role = "receiver",
                        onDataChannelOpened = { channel ->
                            dataChannel = channel
                            channel.registerObserver(object : DataChannel.Observer {
                                override fun onBufferedAmountChange(previousAmount: Long) {}
                                override fun onStateChange() {
                                    if (channel.state() == DataChannel.State.OPEN && !openDeferred.isCompleted) {
                                        openDeferred.complete(channel)
                                    } else if (channel.state() == DataChannel.State.CLOSED) {
                                        frameChannel.close()
                                    }
                                }

                                override fun onMessage(buffer: DataChannel.Buffer) {
                                    val copy = ByteArray(buffer.data.remaining())
                                    buffer.data.get(copy)
                                    val frame = if (buffer.binary) {
                                        IncomingFrame.Binary(copy)
                                    } else {
                                        IncomingFrame.Text(String(copy, Charsets.UTF_8))
                                    }
                                    val sent = frameChannel.trySend(frame)
                                    if (!sent.isSuccess && !frameChannel.isClosedForSend) {
                                        try {
                                            runBlocking { frameChannel.send(frame) }
                                        } catch (_: Exception) {
                                        }
                                    }
                                }
                            })
                            if (channel.state() == DataChannel.State.OPEN && !openDeferred.isCompleted) {
                                openDeferred.complete(channel)
                            }
                        },
                        onStateText = { note ->
                            val cur = _activeTransfer.value
                            if (cur != null && cur.status == TransferStatus.CONNECTING) {
                                _activeTransfer.value = cur.copy(statusNote = note)
                            }
                        },
                        onConnectionFailed = {
                            frameChannel.close()
                            if (!cancelled.get() && !openDeferred.isCompleted) {
                                openDeferred.completeExceptionally(
                                    IllegalStateException("Direct P2P blocked by strict mobile NAT (CGNAT). Try Wi-Fi ↔ Wi-Fi, Hotspot, or add a TURN server in Settings.")
                                )
                            }
                        }
                    )
                ) ?: throw IllegalStateException("Could not create WebRTC PeerConnection")
                peerConnection = pc

                pc.awaitSetRemote(SessionDescription(SessionDescription.Type.OFFER, offerSdp))
                remoteDescSet.set(true)
                flushPendingRemoteCandidates(pc)

                val answer = pc.awaitCreateAnswer()
                pc.awaitSetLocal(answer)
                // Wait up to 2.5s so answer SDP carries full host + STUN srflx candidates
                withTimeoutOrNull(2_500L) { gatheredDeferred.await() }
                val fullAnswerSdp = pc.localDescription?.description?.takeIf { it.isNotBlank() } ?: answer.description

                val ansMsg = JSONObject().apply {
                    put("t", "answer")
                    put("rxId", rxId)
                    put("sdp", fullAnswerSdp)
                }.toString()
                mqttClient.publishEncrypted(code, senderTopic, ansMsg)
                instantTxReady.set(true)
                flushPendingLocalCandidates("receiver")

                _activeTransfer.value = _activeTransfer.value?.copy(
                    statusNote = "4/4 Linking encrypted peer-to-peer tunnel…"
                )

                val dc = withTimeoutOrNull(30_000L) { openDeferred.await() }
                    ?: throw IllegalStateException("P2P tunnel timed out (strict mobile NAT / firewall). Try Wi-Fi or optional TURN server in Settings.")
                mqttClient.close()
                acquireLocks()

                val stubRoom = WormholeRoomDetails(
                    code = code,
                    senderName = senderName,
                    files = List(fileCount) { RemoteFileInfo(it, "File ${it + 1}", 0L, "application/octet-stream") },
                    totalBytes = totalBytes,
                    offerSdp = offerSdp,
                    expiresAtMs = System.currentTimeMillis() + 30 * 60_000L,
                    iceServers = WormholeProtocol.DEFAULT_STUN_SERVERS,
                    turnEnabled = false
                )
                receiveFilesFromChannel(dc, frameChannel, stubRoom, decisionDeferred)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _incomingRequest.value = null
                _activeTransfer.value = TransferProgress(
                    direction = TransferDirection.RECEIVED,
                    peerName = "Wormhole ${WormholeProtocol.formatCode(code)}",
                    mode = ShareMode.WORMHOLE,
                    currentFileName = "Connection failed",
                    currentFileIndex = 1,
                    totalFiles = 1,
                    transferredBytes = 0L,
                    totalBytes = 0L,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.FAILED,
                    errorMessage = e.message ?: "Wormhole connection failed"
                )
                closeSession(clearOverlay = false, cancelJob = false)
            }
        }
    }

    fun clearSessionError() {
        if (_sessionState.value is WormholeSessionState.Error) {
            _sessionState.value = WormholeSessionState.Idle
        }
    }

    fun release() {
        closeSession(clearOverlay = true)
        synchronized(factoryLock) {
            try { factory?.dispose() } catch (_: Exception) {}
            factory = null
        }
    }

    private fun fetchIceServers(serverUrl: String): List<IceServerConfig> {
        val base = WormholeProtocol.normalizeServerUrl(serverUrl) ?: return WormholeProtocol.DEFAULT_STUN_SERVERS
        return try {
            val conn = (java.net.URL("$base/api/ice").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 6_000
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) return WormholeProtocol.DEFAULT_STUN_SERVERS
            val obj = JSONObject(text)
            WormholeProtocol.parseIceServers(obj.optJSONArray("iceServers"))
        } catch (_: Exception) {
            WormholeProtocol.DEFAULT_STUN_SERVERS
        }
    }

    private fun parseIceCandidate(payload: String): IceCandidate? {
        return try {
            val obj = JSONObject(payload)
            val sdp = obj.optString("candidate").takeIf { it.isNotBlank() } ?: return null
            IceCandidate(
                obj.optString("sdpMid", ""),
                obj.optInt("sdpMLineIndex", 0),
                sdp
            )
        } catch (_: Exception) {
            null
        }
    }
}
