package com.senseishare.app.network

import com.senseishare.app.model.RemoteFileInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class WormholeHealthResult(
    val ok: Boolean,
    val turnConfigured: Boolean,
    val message: String
)

data class WormholeRoomCreated(
    val code: String,
    val hostToken: String,
    val expiresAtMs: Long,
    val shareUrl: String,
    val iceServers: List<IceServerConfig>,
    val turnEnabled: Boolean
)

data class WormholeRoomDetails(
    val code: String,
    val senderName: String,
    val files: List<RemoteFileInfo>,
    val totalBytes: Long,
    val offerSdp: String,
    val expiresAtMs: Long,
    val iceServers: List<IceServerConfig>,
    val turnEnabled: Boolean
)

data class WormholeSignalMessage(
    val id: Long,
    val type: String,
    val payload: String
)

data class WormholeSignalPoll(
    val status: String,
    val answerSdp: String?,
    val signals: List<WormholeSignalMessage>
)

/**
 * Minimal zero-dependency HTTP signaling client talking to `remote-worker/` Cloudflare Worker.
 * No file bytes ever pass through this client or server.
 */
class WormholeSignalingClient {

    fun checkHealth(rawServerUrl: String): WormholeHealthResult {
        val base = WormholeProtocol.normalizeServerUrl(rawServerUrl)
            ?: return WormholeHealthResult(false, false, "Enter a valid https:// workers.dev URL")
        return try {
            val (code, body) = execute("GET", "$base/api/health", null, null, timeoutMs = 8_000)
            if (code !in 200..299) {
                return WormholeHealthResult(false, false, "Server returned HTTP $code")
            }
            val obj = JSONObject(body)
            val ok = obj.optBoolean("ok", false)
            val turn = obj.optBoolean("turnConfigured", false)
            if (ok) {
                WormholeHealthResult(
                    ok = true,
                    turnConfigured = turn,
                    message = if (turn) "Online • TURN relay ready" else "Online • STUN direct P2P"
                )
            } else {
                WormholeHealthResult(false, false, "Unexpected health response")
            }
        } catch (e: Exception) {
            WormholeHealthResult(false, false, e.message ?: "Could not reach signaling server")
        }
    }

    fun createRoom(
        serverUrl: String,
        senderId: String,
        senderName: String,
        files: List<RemoteFileInfo>,
        offerSdp: String
    ): WormholeRoomCreated {
        val base = WormholeProtocol.normalizeServerUrl(serverUrl)
            ?: throw IOException("Configure your Wormhole signaling server URL first")
        val filesArr = JSONArray().apply {
            files.forEach { f ->
                put(
                    JSONObject().apply {
                        put("index", f.index)
                        put("name", f.name)
                        put("sizeBytes", f.sizeBytes)
                        put("mimeType", f.mimeType)
                    }
                )
            }
        }
        val reqBody = JSONObject().apply {
            put("senderId", senderId)
            put("senderName", senderName)
            put("files", filesArr)
            put("offerSdp", offerSdp)
        }.toString()

        val (status, body) = execute("POST", "$base/api/rooms", reqBody, null)
        val obj = parseJsonOrThrow(status, body)
        val code = obj.getString("code")
        return WormholeRoomCreated(
            code = code,
            hostToken = obj.getString("hostToken"),
            expiresAtMs = obj.optLong("expiresAt", System.currentTimeMillis() + 30 * 60_000L),
            shareUrl = obj.optString("shareUrl").ifBlank { WormholeProtocol.buildShareUrl(base, code) },
            iceServers = WormholeProtocol.parseIceServers(obj.optJSONArray("iceServers")),
            turnEnabled = obj.optBoolean("turnEnabled", false)
        )
    }

    fun getRoom(serverUrl: String, code: String): WormholeRoomDetails {
        val base = WormholeProtocol.normalizeServerUrl(serverUrl)
            ?: throw IOException("Invalid Wormhole server URL")
        val (status, body) = execute("GET", "$base/api/rooms/$code", null, null)
        if (status == 404) throw IOException("Code $code expired or not found")
        val obj = parseJsonOrThrow(status, body)
        val arr = obj.optJSONArray("files") ?: JSONArray()
        val files = buildList {
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                add(
                    RemoteFileInfo(
                        index = f.optInt("index", i),
                        name = f.optString("name", "file_${i + 1}"),
                        sizeBytes = f.optLong("sizeBytes", 0L),
                        mimeType = f.optString("mimeType", "application/octet-stream")
                    )
                )
            }
        }
        return WormholeRoomDetails(
            code = obj.optString("code", code),
            senderName = obj.optString("senderName", "Sensei Device"),
            files = files,
            totalBytes = obj.optLong("totalBytes", files.sumOf { it.sizeBytes }),
            offerSdp = obj.getString("offerSdp"),
            expiresAtMs = obj.optLong("expiresAt", System.currentTimeMillis() + 15 * 60_000L),
            iceServers = WormholeProtocol.parseIceServers(obj.optJSONArray("iceServers")),
            turnEnabled = obj.optBoolean("turnEnabled", false)
        )
    }

    fun postAnswer(serverUrl: String, code: String, answerSdp: String) {
        val base = WormholeProtocol.normalizeServerUrl(serverUrl) ?: return
        val reqBody = JSONObject().put("answerSdp", answerSdp).toString()
        val (status, body) = execute("POST", "$base/api/rooms/$code/answer", reqBody, null)
        parseJsonOrThrow(status, body)
    }

    fun postSignal(
        serverUrl: String,
        code: String,
        role: String,
        hostToken: String?,
        type: String,
        payloadJson: String
    ) {
        val base = WormholeProtocol.normalizeServerUrl(serverUrl) ?: return
        val reqBody = JSONObject().apply {
            put("role", role)
            put("type", type)
            put("payload", payloadJson)
            if (!hostToken.isNullOrBlank()) put("hostToken", hostToken)
        }.toString()
        execute("POST", "$base/api/rooms/$code/signals", reqBody, hostToken, timeoutMs = 8_000)
    }

    fun pollSignals(
        serverUrl: String,
        code: String,
        role: String,
        hostToken: String?,
        afterId: Long
    ): WormholeSignalPoll? {
        val base = WormholeProtocol.normalizeServerUrl(serverUrl) ?: return null
        val (status, body) = execute(
            "GET",
            "$base/api/rooms/$code/signals?role=$role&after=$afterId",
            null,
            hostToken,
            timeoutMs = 8_000
        )
        if (status == 404) return null
        if (status !in 200..299) return null
        val obj = JSONObject(body)
        val arr = obj.optJSONArray("signals") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                add(
                    WormholeSignalMessage(
                        id = item.optLong("id", 0L),
                        type = item.optString("type", "candidate"),
                        payload = item.optString("payload", "{}")
                    )
                )
            }
        }
        return WormholeSignalPoll(
            status = obj.optString("status", "waiting"),
            answerSdp = obj.optString("answerSdp").takeIf { it.isNotBlank() },
            signals = list
        )
    }

    fun deleteRoom(serverUrl: String, code: String, hostToken: String) {
        val base = WormholeProtocol.normalizeServerUrl(serverUrl) ?: return
        try {
            execute("DELETE", "$base/api/rooms/$code", null, hostToken, timeoutMs = 5_000)
        } catch (_: Exception) {
        }
    }

    private fun parseJsonOrThrow(status: Int, body: String): JSONObject {
        val obj = try {
            JSONObject(body)
        } catch (_: Exception) {
            throw IOException("Server returned HTTP $status")
        }
        if (status !in 200..299 || !obj.optBoolean("ok", true)) {
            throw IOException(obj.optString("error").ifBlank { "Signaling error (HTTP $status)" })
        }
        return obj
    }

    private fun execute(
        method: String,
        urlString: String,
        jsonBody: String?,
        hostToken: String?,
        timeoutMs: Int = 12_000
    ): Pair<Int, String> {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (!hostToken.isNullOrBlank()) {
                setRequestProperty("X-Host-Token", hostToken)
            }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }
}
