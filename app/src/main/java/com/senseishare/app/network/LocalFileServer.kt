package com.senseishare.app.network

import android.content.Context
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.IncomingTransferRequest
import com.senseishare.app.model.RemoteFileInfo
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharedFileItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * High-performance embedded HTTP/1.1 engine for Sensei Share:
 * - Tuned 512 KB TCP buffers + WakeLock/WifiLock protection against screen-off throttling
 * - `GET /` : Clean obsidian browser portal with one-tap "Download All (.ZIP)"
 * - `GET /api/info` : JSON session & file list
 * - `GET /download/{index}` : Range-enabled (206 Partial Content) streaming with resume & CRC32
 * - `GET /api/hash/{index}` : Returns single-pass computed CRC32 hex for integrity verification
 * - `GET /download-all.zip` : Zero-CPU streaming ZIP archive (`NO_COMPRESSION`) at full LAN speed
 * - `POST /api/transfer-request` : Two-way peer push handshake
 * - `POST /api/upload` : Streaming binary receiver into Downloads/SenseiShare with CRC32 echo
 */
class LocalFileServer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val deviceNameProvider: () -> String,
    private val autoAcceptProvider: () -> Boolean,
    private val isBlockedPeer: (String) -> Boolean = { false },
    private val deviceIdProvider: () -> String = { "" },
    private val onTransferProgress: (
        directionSent: Boolean,
        peerName: String,
        fileName: String,
        index: Int,
        totalFiles: Int,
        transferred: Long,
        totalBytes: Long,
        speedBps: Long
    ) -> Unit,
    private val onTransferFinished: (
        directionSent: Boolean,
        peerName: String,
        fileName: String,
        sizeBytes: Long,
        mimeType: String,
        localUri: String?,
        success: Boolean,
        verified: Boolean,
        error: String?
    ) -> Unit,
    private val onIncomingRequest: (IncomingTransferRequest, CompletableDeferred<Boolean>) -> Unit,
    private val isCancelledCheck: () -> Boolean
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    var port: Int = 0
        private set

    @Volatile
    var sessionToken: String = UUID.randomUUID().toString().take(12)
        private set

    @Volatile
    var activeMode: ShareMode = ShareMode.WIFI_LAN

    @Volatile
    private var sharedFiles: List<SharedFileItem> = emptyList()

    private val approvedSessions = ConcurrentHashMap<String, String>()
    private val lastServedCrc32 = ConcurrentHashMap<Int, String>() // index -> CRC32 hex (full-file reads)

    val isRunning: Boolean
        get() = serverSocket != null && serverSocket?.isClosed == false

    fun updateSharedFiles(files: List<SharedFileItem>) {
        sharedFiles = files
        lastServedCrc32.clear()
    }

    fun start(preferredPort: Int = DEFAULT_PORT): Int {
        if (isRunning) return port
        sessionToken = UUID.randomUUID().toString().take(12)
        val socket = try {
            ServerSocket().apply {
                reuseAddress = true
                receiveBufferSize = SOCKET_BUFFER_SIZE
                bind(InetSocketAddress(preferredPort))
            }
        } catch (_: Exception) {
            ServerSocket().apply {
                reuseAddress = true
                receiveBufferSize = SOCKET_BUFFER_SIZE
                bind(InetSocketAddress(0))
            }
        }
        serverSocket = socket
        port = socket.localPort

        acceptJob = scope.launch(Dispatchers.IO) {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    client.tcpNoDelay = true
                    client.sendBufferSize = SOCKET_BUFFER_SIZE
                    client.receiveBufferSize = SOCKET_BUFFER_SIZE
                    client.soTimeout = 45_000
                    launch(Dispatchers.IO) {
                        handleClient(client)
                    }
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }
        return port
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        port = 0
        approvedSessions.clear()
        lastServedCrc32.clear()
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { sock ->
            val input = BufferedInputStream(sock.getInputStream(), IO_BUFFER_SIZE)
            val output = BufferedOutputStream(sock.getOutputStream(), IO_BUFFER_SIZE)

            val requestLine = readLineAscii(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineAscii(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            val path = rawTarget.substringBefore('?')
            val query = parseQuery(rawTarget.substringAfter('?', ""))
            val clientIp = sock.inetAddress?.hostAddress ?: "Peer"

            when {
                method == "GET" && path == "/" -> {
                    val html = buildWebPortalHtml(deviceNameProvider(), sharedFiles)
                    sendResponse(output, 200, "OK", "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
                }

                method == "GET" && path == "/api/ping" -> {
                    val json = JSONObject().apply {
                        put("app", "sensei_share")
                        put("ok", true)
                        put("id", deviceIdProvider())
                        put("deviceName", deviceNameProvider())
                        put("port", port)
                        put("mode", activeMode.name)
                        put("files", sharedFiles.size)
                    }.toString()
                    sendResponse(output, 200, "OK", "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
                }

                method == "GET" && path == "/api/info" -> {
                    val json = buildInfoJson()
                    sendResponse(output, 200, "OK", "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
                }

                method == "GET" && path.startsWith("/api/hash/") -> {
                    val idx = path.removePrefix("/api/hash/").toIntOrNull()
                    val crcHex = if (idx != null) lastServedCrc32[idx] else null
                    if (crcHex != null) {
                        sendResponse(output, 200, "OK", "application/json", """{"index":$idx,"crc32":"$crcHex"}""".toByteArray())
                    } else {
                        sendResponse(output, 404, "Not Found", "application/json", """{"error":"hash_unavailable"}""".toByteArray())
                    }
                }

                method == "GET" && path == "/download-all.zip" -> {
                    streamAllFilesAsZip(output, clientIp)
                }

                method == "GET" && path.startsWith("/download/") -> {
                    val idx = path.removePrefix("/download/").toIntOrNull()
                    val item = if (idx != null && idx in sharedFiles.indices) sharedFiles[idx] else null
                    if (item == null) {
                        sendResponse(output, 404, "Not Found", "text/plain", "File not found".toByteArray())
                    } else {
                        streamFileDownload(output, item, idx!!, sharedFiles.size, headers["range"], clientIp)
                    }
                }

                method == "POST" && path == "/api/transfer-request" -> {
                    val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                    val bodyBytes = readFixedBytes(input, contentLength.coerceAtMost(512_000))
                    handleIncomingTransferRequest(output, bodyBytes, clientIp)
                }

                method == "POST" && path == "/api/upload" -> {
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
                    handleIncomingUpload(input, output, query, contentLength, clientIp)
                }

                method == "OPTIONS" -> {
                    sendResponse(output, 204, "No Content", "text/plain", ByteArray(0))
                }

                else -> {
                    sendResponse(output, 404, "Not Found", "text/plain", "Not Found".toByteArray())
                }
            }
            output.flush()
        }
    }

    private fun buildInfoJson(): String {
        val arr = JSONArray()
        sharedFiles.forEachIndexed { idx, file ->
            arr.put(JSONObject().apply {
                put("index", idx)
                put("name", file.name)
                put("size", file.sizeBytes)
                put("mime", file.mimeType)
                lastServedCrc32[idx]?.let { put("crc32", it) }
            })
        }
        return JSONObject().apply {
            put("app", "sensei_share")
            put("version", 2)
            put("deviceName", deviceNameProvider())
            put("mode", activeMode.name)
            put("token", sessionToken)
            put("supportsRange", true)
            put("supportsZip", sharedFiles.isNotEmpty())
            put("files", arr)
        }.toString()
    }

    private fun streamFileDownload(
        output: OutputStream,
        item: SharedFileItem,
        index: Int,
        totalFiles: Int,
        rangeHeader: String?,
        clientIp: String
    ) {
        val locks = NetworkUtils.acquireTransferLocks(context)
        val totalSize = item.sizeBytes
        val requestedRange = if (rangeHeader != null && totalSize > 0L) {
            RangeHeaderParser.parse(rangeHeader, totalSize)
        } else null

        if (rangeHeader != null && totalSize > 0L && requestedRange == null) {
            locks.release()
            val header = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalSize\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            output.write(header.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            return
        }

        val inStream = try {
            context.contentResolver.openInputStream(item.uri)
        } catch (_: Exception) {
            null
        }
        if (inStream == null) {
            locks.release()
            sendResponse(output, 500, "Internal Server Error", "text/plain", "Unable to open file".toByteArray())
            return
        }

        val startByte = requestedRange?.start ?: 0L
        val endByte = requestedRange?.end ?: (totalSize - 1L)
        val contentLen = if (requestedRange != null) {
            requestedRange.contentLength
        } else {
            totalSize
        }

        val encodedName = URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
        val safeAsciiName = item.name.replace("\"", "_")
        val statusLine = if (requestedRange != null) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val header = buildString {
            append("$statusLine\r\n")
            append("Content-Type: ${item.mimeType.ifBlank { "application/octet-stream" }}\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (contentLen > 0L) append("Content-Length: $contentLen\r\n")
            if (requestedRange != null) {
                append("Content-Range: ${requestedRange.contentRangeHeader}\r\n")
            }
            append("Content-Disposition: attachment; filename=\"$safeAsciiName\"; filename*=UTF-8''$encodedName\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Expose-Headers: X-Sensei-CRC32, Content-Range, Accept-Ranges\r\n")
            append("Connection: close\r\n\r\n")
        }

        val crc = if (startByte == 0L && (totalSize <= 0L || endByte == totalSize - 1L)) CRC32() else null
        val speedTracker = EmaSpeedTracker()
        var sentThisRequest = 0L
        var success = false
        var errorMsg: String? = null
        val buffer = ByteArray(IO_BUFFER_SIZE)
        var lastReportNs = System.nanoTime()

        try {
            output.write(header.toByteArray(StandardCharsets.US_ASCII))
            inStream.use { input ->
                // Skip safely to requested byte offset when resuming
                if (startByte > 0L) {
                    var toSkip = startByte
                    while (toSkip > 0L) {
                        val skipped = input.skip(toSkip)
                        if (skipped > 0L) {
                            toSkip -= skipped
                        } else {
                            val drain = input.read(buffer, 0, minOf(buffer.size.toLong(), toSkip).toInt())
                            if (drain == -1) break
                            toSkip -= drain
                        }
                    }
                }
                speedTracker.reset(startByte)

                while (true) {
                    if (isCancelledCheck()) {
                        errorMsg = "Transfer cancelled"
                        break
                    }
                    val maxRead = if (contentLen > 0L) {
                        val rem = contentLen - sentThisRequest
                        if (rem <= 0L) {
                            success = true
                            break
                        }
                        minOf(buffer.size.toLong(), rem).toInt()
                    } else buffer.size

                    val read = input.read(buffer, 0, maxRead)
                    if (read == -1) {
                        success = true
                        break
                    }
                    output.write(buffer, 0, read)
                    crc?.update(buffer, 0, read)
                    sentThisRequest += read
                    val totalSentSoFar = startByte + sentThisRequest

                    val nowNs = System.nanoTime()
                    if (nowNs - lastReportNs >= 140_000_000L) {
                        val bps = speedTracker.update(totalSentSoFar, nowNs)
                        onTransferProgress(
                            true,
                            clientIp,
                            item.name,
                            index + 1,
                            totalFiles,
                            totalSentSoFar,
                            totalSize.coerceAtLeast(totalSentSoFar),
                            bps
                        )
                        lastReportNs = nowNs
                    }
                }
            }
            output.flush()
            if (success && crc != null) {
                lastServedCrc32[index] = TransferEngineUtils.formatCrc32Hex(crc)
            }
            val finalSent = startByte + sentThisRequest
            onTransferProgress(
                true,
                clientIp,
                item.name,
                index + 1,
                totalFiles,
                finalSent,
                totalSize.coerceAtLeast(finalSent),
                speedTracker.current()
            )
        } catch (e: Exception) {
            errorMsg = e.message ?: "Connection interrupted"
        } finally {
            locks.release()
            // Don't flood history with partial chunk probes during resume
            if (success || errorMsg != null) {
                onTransferFinished(
                    true,
                    clientIp,
                    item.name,
                    if (totalSize > 0L) totalSize else (startByte + sentThisRequest),
                    item.mimeType,
                    item.uriString,
                    success,
                    success && crc != null,
                    errorMsg
                )
            }
        }
    }

    /**
     * Streams all queued files into a single zero-CPU-overhead ZIP (`Deflater.NO_COMPRESSION`)
     * directly over the LAN socket so browser users can grab everything in one tap.
     */
    private fun streamAllFilesAsZip(output: OutputStream, clientIp: String) {
        val snapshot = sharedFiles
        if (snapshot.isEmpty()) {
            sendResponse(output, 404, "Not Found", "text/plain", "No files queued".toByteArray())
            return
        }
        val locks = NetworkUtils.acquireTransferLocks(context)
        val zipName = "SenseiShare_${snapshot.size}_files.zip"
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/zip\r\n")
            append("Content-Disposition: attachment; filename=\"$zipName\"\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }

        val totalBytes = snapshot.sumOf { it.sizeBytes }
        var sentTotal = 0L
        var success = false
        var errorMsg: String? = null
        val speedTracker = EmaSpeedTracker()
        val buffer = ByteArray(IO_BUFFER_SIZE)
        val usedNames = mutableSetOf<String>()
        var lastReportNs = System.nanoTime()

        try {
            output.write(header.toByteArray(StandardCharsets.US_ASCII))
            ZipOutputStream(output).use { zos ->
                zos.setLevel(Deflater.NO_COMPRESSION)
                snapshot.forEachIndexed { idx, item ->
                    if (isCancelledCheck()) return@forEachIndexed
                    val entryName = TransferEngineUtils.uniqueZipEntryName(
                        FormatUtils.sanitizeFileName(item.name),
                        usedNames
                    )
                    val entry = ZipEntry(entryName)
                    zos.putNextEntry(entry)
                    context.contentResolver.openInputStream(item.uri)?.use { src ->
                        while (!isCancelledCheck()) {
                            val r = src.read(buffer)
                            if (r == -1) break
                            zos.write(buffer, 0, r)
                            sentTotal += r
                            val nowNs = System.nanoTime()
                            if (nowNs - lastReportNs >= 140_000_000L) {
                                onTransferProgress(
                                    true,
                                    clientIp,
                                    item.name,
                                    idx + 1,
                                    snapshot.size,
                                    sentTotal,
                                    totalBytes.coerceAtLeast(sentTotal),
                                    speedTracker.update(sentTotal, nowNs)
                                )
                                lastReportNs = nowNs
                            }
                        }
                    }
                    zos.closeEntry()
                }
                zos.finish()
            }
            output.flush()
            success = !isCancelledCheck()
        } catch (e: Exception) {
            errorMsg = e.message ?: "ZIP stream interrupted"
        } finally {
            locks.release()
            onTransferFinished(
                true,
                clientIp,
                zipName,
                sentTotal,
                "application/zip",
                null,
                success,
                false,
                errorMsg
            )
        }
    }

    private suspend fun handleIncomingTransferRequest(
        output: OutputStream,
        bodyBytes: ByteArray,
        clientIp: String
    ) {
        val obj = try {
            JSONObject(String(bodyBytes, StandardCharsets.UTF_8))
        } catch (_: Exception) {
            sendResponse(output, 400, "Bad Request", "application/json", """{"accepted":false}""".toByteArray())
            return
        }

        val senderName = obj.optString("senderName", "Sensei Peer")
        val filesArr = obj.optJSONArray("files") ?: JSONArray()
        val files = buildList {
            for (i in 0 until filesArr.length()) {
                val f = filesArr.getJSONObject(i)
                add(
                    RemoteFileInfo(
                        index = i,
                        name = f.optString("name", "file_$i"),
                        sizeBytes = f.optLong("size", 0L),
                        mimeType = f.optString("mime", "application/octet-stream")
                    )
                )
            }
        }
        val totalBytes = files.sumOf { it.sizeBytes }
        val requestId = UUID.randomUUID().toString().take(12)

        val accepted = when {
            isBlockedPeer(senderName) -> false
            autoAcceptProvider() -> true
            else -> {
                val deferred = CompletableDeferred<Boolean>()
                onIncomingRequest(
                    IncomingTransferRequest(
                        requestId = requestId,
                        senderName = senderName,
                        senderIp = clientIp,
                        files = files,
                        totalBytes = totalBytes
                    ),
                    deferred
                )
                try {
                    deferred.await()
                } catch (_: Exception) {
                    false
                }
            }
        }

        if (accepted) {
            approvedSessions[requestId] = senderName
        }

        val resp = JSONObject().apply {
            put("accepted", accepted)
            put("requestId", requestId)
            put("deviceName", deviceNameProvider())
        }.toString()
        sendResponse(output, 200, "OK", "application/json; charset=utf-8", resp.toByteArray(StandardCharsets.UTF_8))
    }

    private fun handleIncomingUpload(
        input: InputStream,
        output: OutputStream,
        query: Map<String, String>,
        contentLength: Long,
        clientIp: String
    ) {
        val requestId = query["requestId"].orEmpty()
        val senderName = approvedSessions[requestId] ?: if (autoAcceptProvider()) clientIp else {
            sendResponse(output, 403, "Forbidden", "application/json", """{"ok":false,"error":"not_approved"}""".toByteArray())
            return
        }

        val fileName = FormatUtils.sanitizeFileName(query["name"] ?: "received_${System.currentTimeMillis()}")
        val mimeType = query["mime"] ?: "application/octet-stream"
        val expectedSize = query["size"]?.toLongOrNull() ?: contentLength.coerceAtLeast(0L)
        val fileIndex = query["index"]?.toIntOrNull() ?: 1
        val totalFiles = query["total"]?.toIntOrNull() ?: 1

        val handle = NetworkUtils.createDownloadHandle(context, fileName, mimeType)
        if (handle == null) {
            sendResponse(output, 500, "Internal Server Error", "application/json", """{"ok":false}""".toByteArray())
            return
        }

        val locks = NetworkUtils.acquireTransferLocks(context)
        val crc = CRC32()
        val speedTracker = EmaSpeedTracker()
        var received = 0L
        var success = false
        var errorMsg: String? = null
        var lastReportNs = System.nanoTime()
        val buffer = ByteArray(IO_BUFFER_SIZE)

        try {
            handle.outputStream.use { dest ->
                while (true) {
                    if (isCancelledCheck()) {
                        errorMsg = "Cancelled"
                        break
                    }
                    val toRead = if (contentLength >= 0L) {
                        val remaining = contentLength - received
                        if (remaining <= 0L) break
                        minOf(buffer.size.toLong(), remaining).toInt()
                    } else buffer.size

                    val read = input.read(buffer, 0, toRead)
                    if (read == -1) break
                    dest.write(buffer, 0, read)
                    crc.update(buffer, 0, read)
                    received += read

                    val nowNs = System.nanoTime()
                    if (nowNs - lastReportNs >= 140_000_000L) {
                        onTransferProgress(
                            false,
                            senderName,
                            handle.displayName,
                            fileIndex,
                            totalFiles,
                            received,
                            expectedSize.coerceAtLeast(received),
                            speedTracker.update(received, nowNs)
                        )
                        lastReportNs = nowNs
                    }
                }
                dest.flush()
            }
            if (errorMsg == null) success = true
        } catch (e: Exception) {
            errorMsg = e.message ?: "Upload interrupted"
        } finally {
            locks.release()
            handle.onFinalize(success)
            val crcHex = TransferEngineUtils.formatCrc32Hex(crc)
            onTransferFinished(
                false,
                senderName,
                handle.displayName,
                received,
                mimeType,
                if (success) handle.uri.toString() else null,
                success,
                success,
                errorMsg
            )
            if (fileIndex >= totalFiles) {
                approvedSessions.remove(requestId)
            }
            try {
                if (success) {
                    sendResponse(output, 200, "OK", "application/json", """{"ok":true,"bytes":$received,"crc32":"$crcHex"}""".toByteArray())
                } else {
                    sendResponse(output, 500, "Internal Server Error", "application/json", """{"ok":false}""".toByteArray())
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun sendResponse(
        output: OutputStream,
        code: Int,
        status: String,
        contentType: String,
        body: ByteArray
    ) {
        val header = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type, Range\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun readLineAscii(input: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var foundAny = false
        while (true) {
            val b = input.read()
            if (b == -1) return if (foundAny) baos.toString("US-ASCII") else null
            foundAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("US-ASCII")
    }

    private fun readFixedBytes(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == length) out else out.copyOf(offset)
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
                val v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    /**
     * Clean obsidian Web Share Portal served to any phone/PC browser with one-tap ZIP download.
     */
    private fun buildWebPortalHtml(deviceName: String, files: List<SharedFileItem>): String {
        val safeDevice = escapeHtml(deviceName)
        val totalBytes = files.sumOf { it.sizeBytes }
        val zipButton = if (files.size >= 2) {
            """<a class="zipbtn" href="/download-all.zip" download>Download All (.ZIP • ${FormatUtils.formatBytes(totalBytes)})</a>"""
        } else ""

        val fileRows = if (files.isEmpty()) {
            """<div class="empty">No files queued right now. Select files on $safeDevice to begin sharing.</div>"""
        } else {
            files.mapIndexed { idx, f ->
                val cat = FormatUtils.fileCategoryLabel(f.mimeType, f.name)
                val sizeStr = FormatUtils.formatBytes(f.sizeBytes)
                """
                <div class="card">
                    <div class="badge">$cat</div>
                    <div class="meta">
                        <div class="name">${escapeHtml(f.name)}</div>
                        <div class="sub">$sizeStr</div>
                    </div>
                    <a class="btn" href="/download/$idx" download>Download</a>
                </div>
                """.trimIndent()
            }.joinToString("\n")
        }

        return """
            <!doctype html>
            <html lang="en">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Sensei Share — $safeDevice</title>
            <style>
            :root{color-scheme:dark}
            *{box-sizing:border-box;margin:0;padding:0}
            body{background:#060607;color:#f5f5f7;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;min-height:100vh;padding:28px 18px 48px}
            .wrap{max-width:520px;margin:0 auto}
            .brand{display:flex;align-items:center;gap:12px;margin-bottom:22px}
            .mark{width:38px;height:38px;border-radius:11px;background:#141418;border:1px solid #27272e;display:grid;place-items:center}
            .title{font-weight:600;font-size:16px}
            .tag{font-family:monospace;font-size:10px;letter-spacing:1.6px;color:#71717a;margin-top:2px}
            .hero{background:#101014;border:1px solid #24242b;border-radius:18px;padding:18px;margin-bottom:14px}
            .hero h1{font-size:18px;font-weight:600;margin-bottom:4px}
            .hero p{color:#a1a1aa;font-size:13px}
            .zipbtn{display:block;width:100%;text-align:center;text-decoration:none;background:#f5f5f7;color:#050506;font-size:13px;font-weight:700;padding:13px 16px;border-radius:14px;margin-bottom:14px}
            .card{display:flex;align-items:center;gap:12px;background:#121216;border:1px solid #24242b;border-radius:14px;padding:13px;margin-bottom:9px}
            .badge{font-family:monospace;font-size:10px;letter-spacing:1px;color:#d4d4d8;background:#1f1f25;border:1px solid #303039;border-radius:8px;padding:5px 7px;min-width:52px;text-align:center}
            .meta{flex:1;min-width:0}
            .name{font-size:14px;font-weight:500;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
            .sub{font-size:12px;color:#8e8e98;margin-top:2px}
            .btn{text-decoration:none;background:#23232a;color:#f5f5f7;border:1px solid #35353f;font-size:12px;font-weight:600;padding:8px 13px;border-radius:999px;white-space:nowrap}
            .empty{color:#71717a;font-size:13px;text-align:center;padding:30px;background:#101014;border:1px dashed #27272e;border-radius:14px}
            .foot{margin-top:24px;text-align:center;font-family:monospace;font-size:10px;letter-spacing:2px;color:#52525b}
            </style>
            </head>
            <body>
            <div class="wrap">
                <div class="brand">
                    <div class="mark">
                        <svg width="22" height="22" viewBox="0 0 108 108" fill="none">
                            <path d="M34.5 63.5 A24 24 0 0 1 67.5 33.5" stroke="#f5f5f7" stroke-width="8"/>
                            <path d="M73.5 44.5 A24 24 0 0 1 40.5 74.5" stroke="#a1a1aa" stroke-width="8"/>
                            <path d="M79 29 L52 58 L69 43 Z" fill="#f5f5f7"/>
                            <path d="M29 79 L56 50 L39 65 Z" fill="#d4d4d8"/>
                        </svg>
                    </div>
                    <div>
                        <div class="title">Sensei Share</div>
                        <div class="tag">DIRECT • RANGE RESUME • OFFLINE</div>
                    </div>
                </div>
                <div class="hero">
                    <h1>$safeDevice</h1>
                    <p>${files.size} file${if (files.size == 1) "" else "s"} ready • ${FormatUtils.formatBytes(totalBytes)} total</p>
                </div>
                $zipButton
                $fileRows
                <div class="foot">DIRECT LOCAL TRANSFER</div>
            </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    companion object {
        const val DEFAULT_PORT = 47561
        private const val IO_BUFFER_SIZE = 256 * 1024
        private const val SOCKET_BUFFER_SIZE = 512 * 1024
    }
}
