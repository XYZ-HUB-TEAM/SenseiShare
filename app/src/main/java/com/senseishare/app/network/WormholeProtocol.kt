package com.senseishare.app.network

import com.senseishare.app.model.RemoteFileInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.CRC32

/**
 * Target parsed from a 6-digit Wormhole code, instant web link (`.../#482910`),
 * custom Worker share link (`https://worker.dev/482910`), or Sensei Share Wormhole QR payload.
 * When [serverUrl] is null/blank, Sensei Share uses Zero-Setup Instant Signaling (MQTT-WSS + E2EE).
 */
data class WormholeTarget(
    val serverUrl: String? = null,
    val code: String
) {
    val isInstant: Boolean get() = serverUrl.isNullOrBlank()
}

data class IceServerConfig(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null
) {
    val isTurn: Boolean
        get() = urls.any { it.startsWith("turn:", ignoreCase = true) || it.startsWith("turns:", ignoreCase = true) }
}

sealed class WormholeControl {
    data class Manifest(
        val senderName: String,
        val files: List<RemoteFileInfo>,
        val totalBytes: Long
    ) : WormholeControl()

    data object Accept : WormholeControl()
    data object Decline : WormholeControl()

    data class FileStart(
        val index: Int,
        val name: String,
        val sizeBytes: Long,
        val mimeType: String
    ) : WormholeControl()

    data class FileEnd(
        val index: Int,
        val sizeBytes: Long,
        val crc32Unsigned: Long
    ) : WormholeControl()

    data object Done : WormholeControl()
    data class Cancel(val reason: String) : WormholeControl()
}

/**
 * Pure Kotlin protocol helpers for Sensei Share Live P2P Wormhole.
 * Matches both the zero-setup web receiver (`docs/index.html`) and optional `remote-worker/`.
 */
object WormholeProtocol {
    const val DATA_CHANNEL_LABEL = "sensei-wormhole"

    // 32 KB stays safely under SCTP maxMessageSize across Android, Chrome, Firefox, and iOS Safari
    const val CHUNK_SIZE_BYTES = 32 * 1024
    const val MAX_BUFFERED_BYTES = 4 * 1024 * 1024L
    const val LOW_BUFFERED_BYTES = 1 * 1024 * 1024L

    val ROOM_CODE_REGEX = Regex("""^\d{6}$""")
    private val SHARE_URL_REGEX = Regex("""^(https?://[^/?#]+)(?:/(\d{6}))/?$""", RegexOption.IGNORE_CASE)
    private val HASH_CODE_REGEX = Regex("""#(\d{6})\b""")
    private val LOCAL_HOST_REGEX = Regex("""^(localhost|127\.0\.0\.1|10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+)(:\d+)?$""", RegexOption.IGNORE_CASE)

    val DEFAULT_STUN_SERVERS = listOf(
        IceServerConfig(
            urls = listOf(
                "stun:stun.cloudflare.com:3478",
                "stun:stun.l.google.com:19302",
                "stun:stun1.l.google.com:19302"
            )
        )
    )

    fun normalizeServerUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.trimEnd('/').orEmpty()
        if (trimmed.isEmpty()) return null
        val withScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            LOCAL_HOST_REGEX.matches(trimmed.substringBefore('/')) -> "http://$trimmed"
            else -> "https://$trimmed"
        }
        val scheme = withScheme.substringBefore("://").lowercase()
        val afterScheme = withScheme.substringAfter("://")
        val hostPort = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (hostPort.isBlank() || hostPort.contains(' ')) return null
        if (scheme != "https" && scheme != "http") return null
        if (!hostPort.contains('.') && !hostPort.startsWith("localhost", ignoreCase = true)) return null
        return "$scheme://$hostPort"
    }

    fun buildShareUrl(serverUrl: String, code: String): String =
        "${serverUrl.trimEnd('/')}/${code.trim()}"

    fun buildInstantShareUrl(code: String): String =
        "${MqttSignalCodec.DEFAULT_WEB_RECEIVER_URL}#${code.trim()}"

    fun formatCode(code: String): String {
        val digits = code.filter { it.isDigit() }
        return if (digits.length == 6) "${digits.substring(0, 3)} ${digits.substring(3, 6)}" else code
    }

    fun cleanCodeDigits(raw: String?): String =
        raw?.filter { it.isDigit() }.orEmpty()

    /**
     * Parses:
     * - Plain 6-digit code (`482910` or `482 910`) — uses custom [defaultServerUrl] if set, else Zero-Setup Instant
     * - Instant browser link (`https://xyz-hub-team.github.io/SenseiShare/#482910`)
     * - Custom Worker link (`https://sensei-wormhole.example.workers.dev/482910`)
     * - JSON Sensei Share QR payload containing `wormholeCode` (and optional `wormholeServer`)
     */
    fun parseWormholeInput(raw: String?, defaultServerUrl: String? = null): WormholeTarget? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        // Case 1: Sensei Share JSON payload
        if (trimmed.startsWith("{")) {
            return try {
                val obj = JSONObject(trimmed)
                if (obj.optString("app") != "sensei_share") return null
                val code = cleanCodeDigits(obj.optString("wormholeCode"))
                val server = normalizeServerUrl(obj.optString("wormholeServer").ifBlank { null })
                if (ROOM_CODE_REGEX.matches(code)) {
                    WormholeTarget(serverUrl = server, code = code)
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }

        // Case 2: Instant web receiver hash link `https://.../#482910`
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val hashMatch = HASH_CODE_REGEX.find(trimmed)
            if (hashMatch != null) {
                return WormholeTarget(serverUrl = null, code = hashMatch.groupValues[1])
            }
        }

        // Case 3: Custom Worker share URL `https://your-worker.workers.dev/482910`
        val urlMatch = SHARE_URL_REGEX.find(trimmed)
        if (urlMatch != null) {
            val server = normalizeServerUrl(urlMatch.groupValues[1])
            val code = urlMatch.groupValues[2]
            if (server != null && ROOM_CODE_REGEX.matches(code)) {
                return WormholeTarget(serverUrl = server, code = code)
            }
        }

        // Case 4: Plain 6-digit code (allows space or hyphen formatting like `482 910` / `482-910`)
        val digitsOnly = trimmed.replace(" ", "").replace("-", "")
        if (ROOM_CODE_REGEX.matches(digitsOnly)) {
            val server = normalizeServerUrl(defaultServerUrl)
            return WormholeTarget(serverUrl = server, code = digitsOnly)
        }

        return null
    }

    fun looksLikeBareCode(raw: String?): Boolean {
        val digitsOnly = raw?.trim()?.replace(" ", "")?.replace("-", "").orEmpty()
        return ROOM_CODE_REGEX.matches(digitsOnly)
    }

    fun parseIceServers(arr: JSONArray?): List<IceServerConfig> {
        if (arr == null || arr.length() == 0) return DEFAULT_STUN_SERVERS
        val parsed = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val urlsList = mutableListOf<String>()
                val urlsArr = obj.optJSONArray("urls")
                if (urlsArr != null) {
                    for (j in 0 until urlsArr.length()) {
                        urlsArr.optString(j).takeIf { it.isNotBlank() }?.let(urlsList::add)
                    }
                } else {
                    obj.optString("urls").takeIf { it.isNotBlank() }?.let(urlsList::add)
                    obj.optString("url").takeIf { it.isNotBlank() }?.let(urlsList::add)
                }
                if (urlsList.isNotEmpty()) {
                    add(
                        IceServerConfig(
                            urls = urlsList,
                            username = obj.optString("username").takeIf { it.isNotBlank() },
                            credential = obj.optString("credential").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }
        return parsed.ifEmpty { DEFAULT_STUN_SERVERS }
    }

    fun encodeManifest(senderName: String, files: List<RemoteFileInfo>, totalBytes: Long): String {
        val arr = JSONArray()
        files.forEach { f ->
            arr.put(
                JSONObject().apply {
                    put("index", f.index)
                    put("name", f.name)
                    put("size", f.sizeBytes)
                    put("mime", f.mimeType)
                }
            )
        }
        return JSONObject().apply {
            put("t", "manifest")
            put("sender", senderName)
            put("files", arr)
            put("totalBytes", totalBytes)
        }.toString()
    }

    fun encodeAccept(): String = JSONObject().put("t", "accept").toString()
    fun encodeDecline(): String = JSONObject().put("t", "decline").toString()

    fun encodeFileStart(file: RemoteFileInfo): String = JSONObject().apply {
        put("t", "file_start")
        put("index", file.index)
        put("name", file.name)
        put("size", file.sizeBytes)
        put("mime", file.mimeType)
    }.toString()

    fun encodeFileEnd(index: Int, sizeBytes: Long, crc32Unsigned: Long): String = JSONObject().apply {
        put("t", "file_end")
        put("index", index)
        put("size", sizeBytes)
        put("crc32", crc32Unsigned and 0xFFFFFFFFL)
    }.toString()

    fun encodeDone(): String = JSONObject().put("t", "done").toString()

    fun encodeCancel(reason: String): String = JSONObject().apply {
        put("t", "cancel")
        put("reason", reason)
    }.toString()

    fun parseControl(raw: String): WormholeControl? {
        return try {
            val obj = JSONObject(raw)
            when (obj.optString("t")) {
                "manifest" -> {
                    val sender = obj.optString("sender", "Remote Peer")
                    val arr = obj.optJSONArray("files") ?: JSONArray()
                    val files = buildList {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            add(
                                RemoteFileInfo(
                                    index = item.optInt("index", i),
                                    name = item.optString("name", "file_${i + 1}"),
                                    sizeBytes = item.optLong("size", 0L),
                                    mimeType = item.optString("mime", "application/octet-stream")
                                )
                            )
                        }
                    }
                    val total = obj.optLong("totalBytes", files.sumOf { it.sizeBytes })
                    WormholeControl.Manifest(sender, files, total)
                }
                "accept" -> WormholeControl.Accept
                "decline" -> WormholeControl.Decline
                "file_start" -> WormholeControl.FileStart(
                    index = obj.optInt("index", 0),
                    name = obj.optString("name", "file"),
                    sizeBytes = obj.optLong("size", 0L),
                    mimeType = obj.optString("mime", "application/octet-stream")
                )
                "file_end" -> WormholeControl.FileEnd(
                    index = obj.optInt("index", 0),
                    sizeBytes = obj.optLong("size", 0L),
                    crc32Unsigned = obj.optLong("crc32", 0L) and 0xFFFFFFFFL
                )
                "done" -> WormholeControl.Done
                "cancel" -> WormholeControl.Cancel(obj.optString("reason", "Transfer cancelled"))
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun unsignedCrc32(crc: CRC32): Long = crc.value and 0xFFFFFFFFL
}
