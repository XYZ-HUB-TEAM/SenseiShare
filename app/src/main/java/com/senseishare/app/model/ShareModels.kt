package com.senseishare.app.model

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class AppTab(val label: String) {
    HOME("Home"),
    SEND("Send"),
    RECEIVE("Receive"),
    HISTORY("History")
}

enum class ShareMode(val badge: String, val subtitle: String) {
    WIFI_LAN("WI-FI LAN", "Same Wi-Fi • NSD + HTTP"),
    HOTSPOT("OFFLINE HOTSPOT", "No router • LocalOnlyHotspot"),
    BROWSER("BROWSER LINK", "Any phone or PC can open"),
    WORMHOLE("WORMHOLE P2P", "Internet • Direct WebRTC")
}

enum class TransferDirection { SENT, RECEIVED }

enum class TransferStatus { CONNECTING, ACTIVE, COMPLETED, FAILED, CANCELLED }

data class SharedFileItem(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String
) {
    val uri: Uri get() = Uri.parse(uriString)
}

data class RemoteFileInfo(
    val index: Int,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String
)

data class NearbyPeer(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val mode: ShareMode = ShareMode.WIFI_LAN,
    val lastSeenMs: Long = System.currentTimeMillis()
) {
    val baseUrl: String get() = "http://$host:$port"
}

data class HotspotCredentials(
    val ssid: String,
    val password: String,
    val gatewayIp: String = "192.168.43.1",
    val security: String = "wpa2"
) {
    /** Standard Wi-Fi QR string so any stock camera app (or Sensei Share) can connect automatically. */
    fun toWifiQrString(): String {
        val escSsid = escapeWifiQr(ssid)
        val escPass = escapeWifiQr(password)
        val auth = when {
            password.isBlank() || security.equals("open", ignoreCase = true) -> "nopass"
            security.equals("wpa3", ignoreCase = true) -> "SAE"
            else -> "WPA"
        }
        return if (auth == "nopass") {
            "WIFI:T:nopass;S:$escSsid;;"
        } else {
            "WIFI:T:$auth;S:$escSsid;P:$escPass;;"
        }
    }

    companion object {
        private fun escapeWifiQr(value: String): String = value
            .replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(":", "\\:")

        private fun unescapeWifiQr(value: String): String {
            val sb = StringBuilder(value.length)
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '\\' && i + 1 < value.length) {
                    sb.append(value[i + 1])
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }

        /** Parses standard `WIFI:T:WPA;S:...;P:...;;` QR payloads (supports WPA2, WPA3/SAE, and nopass). */
        fun parseWifiQr(raw: String): HotspotCredentials? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("WIFI:", ignoreCase = true)) return null
            val body = trimmed.substring(5)
            val fields = mutableMapOf<String, String>()
            val token = StringBuilder()
            var key: String? = null
            var i = 0
            while (i < body.length) {
                val c = body[i]
                when {
                    c == '\\' && i + 1 < body.length -> {
                        token.append(c).append(body[i + 1])
                        i += 2
                    }
                    c == ':' && key == null -> {
                        key = token.toString().uppercase()
                        token.setLength(0)
                        i++
                    }
                    c == ';' -> {
                        if (key != null) {
                            fields[key] = unescapeWifiQr(token.toString())
                        }
                        key = null
                        token.setLength(0)
                        i++
                    }
                    else -> {
                        token.append(c)
                        i++
                    }
                }
            }
            val ssid = fields["S"]?.takeIf { it.isNotBlank() } ?: return null
            val pass = fields["P"].orEmpty()
            val secRaw = fields["T"]?.uppercase().orEmpty()
            val security = when {
                secRaw == "NOPASS" || pass.isBlank() -> "open"
                secRaw == "SAE" -> "wpa3"
                else -> "wpa2"
            }
            return HotspotCredentials(
                ssid = ssid,
                password = pass,
                security = security
            )
        }
    }
}

/**
 * Encoded inside the primary Sensei Share QR code so either a Sensei Share app
 * OR a plain browser/camera understands how to connect.
 */
data class SharePayload(
    val url: String,
    val deviceName: String,
    val mode: ShareMode,
    val sessionToken: String,
    val fileCount: Int,
    val totalBytes: Long,
    val hotspotSsid: String? = null,
    val hotspotPassword: String? = null,
    val hotspotSecurity: String? = null,
    val wormholeCode: String? = null,
    val wormholeServer: String? = null
) {
    fun toJsonString(): String {
        val obj = JSONObject().apply {
            put("app", "sensei_share")
            put("v", 3)
            put("url", url)
            put("name", deviceName)
            put("mode", mode.name)
            put("token", sessionToken)
            put("count", fileCount)
            put("bytes", totalBytes)
            if (!hotspotSsid.isNullOrBlank()) put("ssid", hotspotSsid)
            if (!hotspotPassword.isNullOrBlank()) put("pass", hotspotPassword)
            if (!hotspotSecurity.isNullOrBlank()) put("sec", hotspotSecurity)
            if (!wormholeCode.isNullOrBlank()) put("wormholeCode", wormholeCode)
            if (!wormholeServer.isNullOrBlank()) put("wormholeServer", wormholeServer)
        }
        return obj.toString()
    }

    companion object {
        private val WORMHOLE_URL_RE = Regex("""^(https?://[^/?#]+)/(\d{6})/?$""", RegexOption.IGNORE_CASE)

        fun parse(raw: String): SharePayload? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            // Case 1: Sensei Share JSON QR payload
            if (trimmed.startsWith("{")) {
                return try {
                    val obj = JSONObject(trimmed)
                    if (obj.optString("app") != "sensei_share") return null
                    val modeName = obj.optString("mode", ShareMode.WIFI_LAN.name)
                    val mode = ShareMode.entries.firstOrNull { it.name == modeName } ?: ShareMode.WIFI_LAN
                    val url = obj.optString("url").trimEnd('/')
                    val ssid = obj.optString("ssid").takeIf { it.isNotBlank() }
                    val whCode = obj.optString("wormholeCode").takeIf { it.isNotBlank() }
                    val whServer = obj.optString("wormholeServer").takeIf { it.isNotBlank() }
                    if (url.isBlank() && ssid == null && whCode == null) return null
                    SharePayload(
                        url = url,
                        deviceName = obj.optString("name", "Sensei Device"),
                        mode = mode,
                        sessionToken = obj.optString("token", ""),
                        fileCount = obj.optInt("count", 0),
                        totalBytes = obj.optLong("bytes", 0L),
                        hotspotSsid = ssid,
                        hotspotPassword = obj.optString("pass").takeIf { it.isNotBlank() },
                        hotspotSecurity = obj.optString("sec").takeIf { it.isNotBlank() },
                        wormholeCode = whCode,
                        wormholeServer = whServer
                    )
                } catch (_: Exception) {
                    null
                }
            }

            // Case 2: Wormhole remote share link (https://<worker>.workers.dev/482910)
            val whMatch = WORMHOLE_URL_RE.find(trimmed)
            if (whMatch != null) {
                val server = whMatch.groupValues[1].trimEnd('/')
                val code = whMatch.groupValues[2]
                return SharePayload(
                    url = "$server/$code",
                    deviceName = "Wormhole Peer",
                    mode = ShareMode.WORMHOLE,
                    sessionToken = "",
                    fileCount = 0,
                    totalBytes = 0L,
                    wormholeCode = code,
                    wormholeServer = server
                )
            }

            // Case 3: Direct HTTP URL (e.g., copied browser link or IP:port)
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                return SharePayload(
                    url = trimmed.trimEnd('/'),
                    deviceName = "Nearby Device",
                    mode = ShareMode.WIFI_LAN,
                    sessionToken = "",
                    fileCount = 0,
                    totalBytes = 0L
                )
            }

            // Case 4: Shorthand IPv4:port typed manually
            val ipPortRegex = Regex("""^(\d{1,3}\.){3}\d{1,3}(:\d{2,5})?$""")
            if (ipPortRegex.matches(trimmed)) {
                val withPort = if (":" in trimmed) trimmed else "$trimmed:47561"
                return SharePayload(
                    url = "http://$withPort",
                    deviceName = "Direct IP Peer",
                    mode = ShareMode.WIFI_LAN,
                    sessionToken = "",
                    fileCount = 0,
                    totalBytes = 0L
                )
            }

            return null
        }
    }
}

data class TransferProgress(
    val id: String = UUID.randomUUID().toString(),
    val direction: TransferDirection,
    val peerName: String,
    val mode: ShareMode,
    val currentFileName: String,
    val currentFileIndex: Int,
    val totalFiles: Int,
    val transferredBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val speedHistoryMbps: List<Float> = emptyList(),
    val status: TransferStatus = TransferStatus.ACTIVE,
    val errorMessage: String? = null,
    val verified: Boolean = false,
    val statusNote: String? = null,
    val showWifiSettingsAction: Boolean = false,
    val completedFiles: List<TransferHistoryRecord> = emptyList()
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) {
            if (status == TransferStatus.COMPLETED) 1f else 0f
        } else {
            (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        }

    val etaSeconds: Long
        get() {
            if (speedBytesPerSec <= 0L || totalBytes <= transferredBytes) return 0L
            return ((totalBytes - transferredBytes) / speedBytesPerSec).coerceAtLeast(1L)
        }
}

data class IncomingTransferRequest(
    val requestId: String,
    val senderName: String,
    val senderIp: String,
    val files: List<RemoteFileInfo>,
    val totalBytes: Long
)

data class TransferHistoryRecord(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val peerName: String,
    val direction: TransferDirection,
    val mode: ShareMode,
    val status: TransferStatus,
    val timestampMs: Long = System.currentTimeMillis(),
    val localUriString: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("fileName", fileName)
        put("sizeBytes", sizeBytes)
        put("mimeType", mimeType)
        put("peerName", peerName)
        put("direction", direction.name)
        put("mode", mode.name)
        put("status", status.name)
        put("timestampMs", timestampMs)
        if (localUriString != null) put("localUriString", localUriString)
    }

    companion object {
        fun fromJson(obj: JSONObject): TransferHistoryRecord = TransferHistoryRecord(
            id = obj.optString("id", UUID.randomUUID().toString()),
            fileName = obj.optString("fileName", "Unknown"),
            sizeBytes = obj.optLong("sizeBytes", 0L),
            mimeType = obj.optString("mimeType", "*/*"),
            peerName = obj.optString("peerName", "Sensei Peer"),
            direction = TransferDirection.entries.firstOrNull {
                it.name == obj.optString("direction")
            } ?: TransferDirection.RECEIVED,
            mode = ShareMode.entries.firstOrNull {
                it.name == obj.optString("mode")
            } ?: ShareMode.WIFI_LAN,
            status = TransferStatus.entries.firstOrNull {
                it.name == obj.optString("status")
            } ?: TransferStatus.COMPLETED,
            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
            localUriString = obj.optString("localUriString").takeIf { it.isNotBlank() }
        )

        fun listToJson(items: List<TransferHistoryRecord>): String {
            val arr = JSONArray()
            items.take(120).forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJson(raw: String): List<TransferHistoryRecord> {
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        add(fromJson(arr.getJSONObject(i)))
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

enum class SnowMode(val label: String, val flakeCount: Int) {
    OFF("Off", 0),
    CALM("Calm", 44),
    HEAVY("Heavy", 88)
}

data class AppSettings(
    val deviceName: String,
    val autoAcceptSameWifi: Boolean = false,
    val autoFallbackHotspot: Boolean = true,
    val hapticFeedback: Boolean = true,
    val replaySplashOnLaunch: Boolean = true,
    val wormholeServerUrl: String = "",
    val appLockEnabled: Boolean = false,
    val snowMode: SnowMode = SnowMode.CALM,
    val motionBlurEnabled: Boolean = true,
    val trustedPeerNames: Set<String> = emptySet(),
    val blockedPeerNames: Set<String> = emptySet()
)
