package com.senseishare.app.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight zero-setup signaling transport over TLS WebSockets (`wss://`) using MQTT 3.1.1.
 * Automatically tries primary (`broker.emqx.io`) and backup (`broker.hivemq.com`) brokers,
 * and encrypts every signaling envelope with AES-256-GCM keyed from the 6-digit Wormhole code.
 */
class MqttSignalClient(
    private val scope: CoroutineScope
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null
    private var pingJob: Job? = null
    private val closed = AtomicBoolean(false)
    private val packetId = AtomicInteger(1)

    @Volatile
    var activeBrokerUrl: String = ""
        private set

    suspend fun connectAndSubscribe(
        code: String,
        subTopic: String,
        brokers: List<String> = listOf(
            MqttSignalCodec.DEFAULT_PRIMARY_BROKER,
            MqttSignalCodec.DEFAULT_BACKUP_BROKER
        ),
        onEncryptedMessage: (topic: String, plaintextJson: String) -> Unit,
        onDisconnected: (String) -> Unit
    ): String {
        closed.set(false)
        var lastError = "Could not connect to Wormhole signaling"
        for (brokerUrl in brokers) {
            try {
                connectSingle(brokerUrl, code, subTopic, onEncryptedMessage, onDisconnected)
                activeBrokerUrl = brokerUrl
                return brokerUrl
            } catch (e: Exception) {
                lastError = e.message ?: "Broker $brokerUrl failed"
                closeSocketOnly()
            }
        }
        throw IOException("Zero-setup signaling unreachable: $lastError")
    }

    private suspend fun connectSingle(
        brokerUrl: String,
        code: String,
        subTopic: String,
        onEncryptedMessage: (topic: String, plaintextJson: String) -> Unit,
        onDisconnected: (String) -> Unit
    ) {
        val connAck = CompletableDeferred<Boolean>()
        val subAck = CompletableDeferred<Boolean>()
        val clientId = "ss-" + UUID.randomUUID().toString().replace("-", "").take(12)

        val request = Request.Builder()
            .url(brokerUrl)
            .header("Sec-WebSocket-Protocol", "mqtt")
            .build()

        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val pkt = MqttSignalCodec.encodeConnect(clientId, keepAliveSec = 30)
                webSocket.send(pkt.toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val frames = MqttSignalCodec.decodeFrames(bytes.toByteArray())
                for (frame in frames) {
                    when (frame) {
                        is MqttSignalCodec.ConnAck -> {
                            if (frame.ok) {
                                connAck.complete(true)
                                val sub = MqttSignalCodec.encodeSubscribe(packetId.getAndIncrement(), subTopic)
                                webSocket.send(sub.toByteString())
                            } else {
                                connAck.complete(false)
                            }
                        }
                        MqttSignalCodec.SubAck -> {
                            subAck.complete(true)
                        }
                        is MqttSignalCodec.PublishFrame -> {
                            val plaintext = MqttSignalCodec.decryptSignal(code, frame.payload)
                            if (plaintext != null) {
                                onEncryptedMessage(frame.topic, plaintext)
                            }
                        }
                        MqttSignalCodec.PingResp -> {}
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!connAck.isCompleted) connAck.completeExceptionally(t)
                if (!subAck.isCompleted) subAck.completeExceptionally(t)
                if (!closed.get() && this@MqttSignalClient.webSocket === webSocket) {
                    onDisconnected(t.message ?: "Signaling connection lost")
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!connAck.isCompleted) connAck.complete(false)
                if (!subAck.isCompleted) subAck.complete(false)
                if (!closed.get() && this@MqttSignalClient.webSocket === webSocket) {
                    onDisconnected(reason.ifBlank { "Signaling connection closed" })
                }
            }
        })
        webSocket = ws

        val connected = withTimeoutOrNull(8_000L) { connAck.await() } ?: false
        if (!connected) throw IOException("Broker CONNACK failed for $brokerUrl")

        val subscribed = withTimeoutOrNull(6_000L) { subAck.await() } ?: false
        if (!subscribed) throw IOException("Broker SUBACK failed for $brokerUrl")

        pingJob?.cancel()
        pingJob = scope.launch(Dispatchers.IO) {
            while (isActive && !closed.get()) {
                delay(18_000L)
                if (!closed.get()) {
                    try {
                        webSocket?.send(MqttSignalCodec.encodePingReq().toByteString())
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }
    }

    fun publishEncrypted(code: String, topic: String, plaintextJson: String): Boolean {
        val ws = webSocket ?: return false
        return try {
            val env = MqttSignalCodec.encryptSignal(code, plaintextJson)
            val pkt = MqttSignalCodec.encodePublish(topic, env)
            ws.send(pkt.toByteString())
        } catch (_: Exception) {
            false
        }
    }

    private fun closeSocketOnly() {
        pingJob?.cancel()
        pingJob = null
        val ws = webSocket
        webSocket = null
        try { ws?.send(MqttSignalCodec.encodeDisconnect().toByteString()) } catch (_: Exception) {}
        try { ws?.close(1000, "done") } catch (_: Exception) {}
    }

    fun close() {
        closed.set(true)
        closeSocketOnly()
    }
}
