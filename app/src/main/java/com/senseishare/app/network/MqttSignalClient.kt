package com.senseishare.app.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import org.json.JSONObject
import java.io.IOException
import java.util.Collections
import java.util.LinkedHashMap
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Multi-broker TLS WebSocket (`wss://`) MQTT 3.1.1 signaling client.
 *
 * Fixes the v1.0.9 dual-broker split-brain bug:
 * - Connects to ALL brokers (`broker.emqx.io` AND `broker.hivemq.com`) in parallel.
 * - Broadcasts every AES-256-GCM encrypted message across every live broker socket.
 * - Deduplicates incoming messages by `mid` so even if one phone is behind a carrier firewall
 *   that drops one broker, both phones still complete the WebRTC handshake cleanly.
 */
class MqttSignalClient(
    private val scope: CoroutineScope
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private class BrokerConn(val url: String, @Volatile var ws: WebSocket? = null)

    private val connections = CopyOnWriteArrayList<BrokerConn>()
    private var pingJob: Job? = null
    private val closed = AtomicBoolean(false)
    private val packetId = AtomicInteger(1)

    // Bounded insertion-order LRU set for cross-broker message deduplication
    private val seenIds: MutableSet<String> = Collections.synchronizedSet(
        Collections.newSetFromMap(
            object : LinkedHashMap<String, Boolean>(256, 0.75f, false) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
                    size > 300
            }
        )
    )

    val connectedBrokerCount: Int
        get() = connections.count { it.ws != null }

    suspend fun connectAndSubscribe(
        code: String,
        subTopic: String,
        brokers: List<String> = listOf(
            MqttSignalCodec.DEFAULT_PRIMARY_BROKER,
            MqttSignalCodec.DEFAULT_BACKUP_BROKER
        ),
        onEncryptedMessage: (topic: String, plaintextJson: String) -> Unit,
        onAllDisconnected: (String) -> Unit
    ): Int {
        close()
        closed.set(false)
        seenIds.clear()

        val errors = Collections.synchronizedList(mutableListOf<String>())
        val connected = coroutineScope {
            brokers.map { url ->
                async(Dispatchers.IO) {
                    try {
                        val conn = connectSingle(url, code, subTopic, onEncryptedMessage) { reason ->
                            connections.removeAll { it.url == url }
                            if (!closed.get() && connections.isEmpty()) {
                                onAllDisconnected(reason)
                            }
                        }
                        connections.add(conn)
                        true
                    } catch (e: Exception) {
                        errors.add("$url: ${e.message ?: "failed"}")
                        false
                    }
                }
            }.awaitAll()
        }

        val liveCount = connected.count { it }
        if (liveCount == 0) {
            throw IOException(
                "Could not reach signaling brokers (${errors.joinToString(" | ").take(140)})"
            )
        }

        pingJob?.cancel()
        pingJob = scope.launch(Dispatchers.IO) {
            while (isActive && !closed.get()) {
                delay(18_000L)
                if (closed.get()) break
                val pingFrame = MqttSignalCodec.encodePingReq().toByteString()
                for (conn in connections) {
                    try {
                        conn.ws?.send(pingFrame)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        return liveCount
    }

    private suspend fun connectSingle(
        brokerUrl: String,
        code: String,
        subTopic: String,
        onEncryptedMessage: (topic: String, plaintextJson: String) -> Unit,
        onDisconnected: (String) -> Unit
    ): BrokerConn {
        val connAck = CompletableDeferred<Boolean>()
        val subAck = CompletableDeferred<Boolean>()
        val clientId = "ss-" + UUID.randomUUID().toString().replace("-", "").take(12)
        val holder = BrokerConn(brokerUrl)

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
                                val sub = MqttSignalCodec.encodeSubscribe(
                                    packetId.getAndIncrement(),
                                    subTopic
                                )
                                webSocket.send(sub.toByteString())
                            } else {
                                connAck.complete(false)
                            }
                        }
                        MqttSignalCodec.SubAck -> {
                            subAck.complete(true)
                        }
                        is MqttSignalCodec.PublishFrame -> {
                            val plaintext = MqttSignalCodec.decryptSignal(code, frame.payload) ?: continue
                            val msgId = try {
                                JSONObject(plaintext).optString("mid").takeIf { it.isNotBlank() }
                            } catch (_: Exception) {
                                null
                            }
                            if (msgId != null && !seenIds.add(msgId)) {
                                // Already delivered via the other broker
                                continue
                            }
                            onEncryptedMessage(frame.topic, plaintext)
                        }
                        MqttSignalCodec.PingResp -> {}
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                holder.ws = null
                if (!connAck.isCompleted) connAck.completeExceptionally(t)
                if (!subAck.isCompleted) subAck.completeExceptionally(t)
                if (!closed.get()) {
                    onDisconnected(t.message ?: "Signaling connection lost")
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                holder.ws = null
                if (!connAck.isCompleted) connAck.complete(false)
                if (!subAck.isCompleted) subAck.complete(false)
                if (!closed.get()) {
                    onDisconnected(reason.ifBlank { "Signaling connection closed" })
                }
            }
        })
        holder.ws = ws

        try {
            val connected = withTimeoutOrNull(8_000L) { connAck.await() } ?: false
            if (!connected) throw IOException("CONNACK timeout/rejected")
            val subscribed = withTimeoutOrNull(6_000L) { subAck.await() } ?: false
            if (!subscribed) throw IOException("SUBACK timeout")
        } catch (e: Exception) {
            holder.ws = null
            try { ws.close(1000, "abort") } catch (_: Exception) {}
            throw e
        }
        return holder
    }

    fun publishEncrypted(code: String, topic: String, plaintextJson: String): Boolean {
        val snapshot = connections.toList()
        if (snapshot.isEmpty()) return false
        return try {
            // Attach a unique message ID so dual-broker delivery deduplicates cleanly on receiver
            val stamped = try {
                val obj = JSONObject(plaintextJson)
                if (!obj.has("mid")) {
                    obj.put("mid", UUID.randomUUID().toString().replace("-", "").take(12))
                }
                obj.toString()
            } catch (_: Exception) {
                plaintextJson
            }
            val env = MqttSignalCodec.encryptSignal(code, stamped)
            val pkt = MqttSignalCodec.encodePublish(topic, env).toByteString()
            var anySent = false
            for (conn in snapshot) {
                val ws = conn.ws ?: continue
                if (try { ws.send(pkt) } catch (_: Exception) { false }) {
                    anySent = true
                }
            }
            anySent
        } catch (_: Exception) {
            false
        }
    }

    fun close() {
        closed.set(true)
        pingJob?.cancel()
        pingJob = null
        val snapshot = connections.toList()
        connections.clear()
        val disc = MqttSignalCodec.encodeDisconnect().toByteString()
        for (conn in snapshot) {
            val ws = conn.ws
            conn.ws = null
            try { ws?.send(disc) } catch (_: Exception) {}
            try { ws?.close(1000, "done") } catch (_: Exception) {}
        }
    }
}
