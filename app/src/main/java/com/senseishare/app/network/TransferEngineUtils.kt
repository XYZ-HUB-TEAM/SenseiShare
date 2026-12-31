package com.senseishare.app.network

import com.senseishare.app.model.NearbyPeer
import java.util.Locale
import java.util.zip.CRC32

/**
 * Inclusive byte range parsed from an HTTP `Range` request header.
 */
data class ByteRange(
    val start: Long,
    val end: Long,
    val totalLength: Long
) {
    val contentLength: Long get() = (end - start + 1L).coerceAtLeast(0L)
    val contentRangeHeader: String get() = "bytes $start-$end/$totalLength"
}

/**
 * Parses single-range HTTP `Range: bytes=...` headers for resume & video seeking.
 */
object RangeHeaderParser {
    fun parse(rawHeader: String?, totalLength: Long): ByteRange? {
        if (rawHeader.isNullOrBlank() || totalLength <= 0L) return null
        val header = rawHeader.trim()
        if (!header.startsWith("bytes=", ignoreCase = true)) return null
        val spec = header.substringAfter("=").substringBefore(",").trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null

        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()

        return try {
            when {
                // Suffix range: bytes=-500
                startStr.isEmpty() && endStr.isNotEmpty() -> {
                    val suffix = endStr.toLong()
                    if (suffix <= 0L) return null
                    val start = (totalLength - suffix).coerceAtLeast(0L)
                    ByteRange(start = start, end = totalLength - 1L, totalLength = totalLength)
                }
                // Open-ended range: bytes=1024-
                startStr.isNotEmpty() && endStr.isEmpty() -> {
                    val start = startStr.toLong()
                    if (start < 0L || start >= totalLength) return null
                    ByteRange(start = start, end = totalLength - 1L, totalLength = totalLength)
                }
                // Closed range: bytes=0-1023
                startStr.isNotEmpty() && endStr.isNotEmpty() -> {
                    val start = startStr.toLong()
                    val end = endStr.toLong().coerceAtMost(totalLength - 1L)
                    if (start < 0L || start > end || start >= totalLength) return null
                    ByteRange(start = start, end = end, totalLength = totalLength)
                }
                else -> null
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}

/**
 * Exponential Moving Average (EMA) speed tracker for smooth, responsive MB/s readouts.
 */
class EmaSpeedTracker(private val alpha: Double = 0.35) {
    private var initialized: Boolean = false
    private var lastTimeNs: Long = 0L
    private var lastBytes: Long = 0L
    private var smoothedBps: Double = 0.0

    fun reset(startBytes: Long = 0L, nowNs: Long = System.nanoTime()) {
        initialized = true
        lastTimeNs = nowNs
        lastBytes = startBytes
        smoothedBps = 0.0
    }

    fun update(currentBytes: Long, nowNs: Long = System.nanoTime()): Long {
        if (!initialized) {
            reset(currentBytes, nowNs)
            return 0L
        }
        val dtSec = (nowNs - lastTimeNs) / 1_000_000_000.0
        if (dtSec <= 0.02) return smoothedBps.toLong()

        val deltaBytes = (currentBytes - lastBytes).coerceAtLeast(0L)
        val instantBps = deltaBytes / dtSec
        smoothedBps = if (smoothedBps <= 0.0) {
            instantBps
        } else {
            alpha * instantBps + (1.0 - alpha) * smoothedBps
        }
        lastTimeNs = nowNs
        lastBytes = currentBytes
        return smoothedBps.toLong()
    }

    fun current(): Long = smoothedBps.toLong()
}

/**
 * Deduplicates nearby peers discovered simultaneously via NSD/mDNS and UDP beacons.
 */
object PeerDeduplicator {
    fun upsert(existing: List<NearbyPeer>, candidate: NearbyPeer, nowMs: Long = System.currentTimeMillis()): List<NearbyPeer> {
        val updated = candidate.copy(lastSeenMs = nowMs)
        val normalizedId = extractNormalizedId(updated.id)
        val filtered = existing.filterNot { peer ->
            val sameEndpoint = peer.host == updated.host && peer.port == updated.port
            val sameNormalizedId = normalizedId.isNotBlank() && extractNormalizedId(peer.id) == normalizedId
            sameEndpoint || sameNormalizedId
        }
        return (filtered + updated).sortedBy { it.name.lowercase(Locale.US) }
    }

    fun pruneStale(peers: List<NearbyPeer>, maxAgeMs: Long = 12_000L, nowMs: Long = System.currentTimeMillis()): List<NearbyPeer> {
        return peers.filter { nowMs - it.lastSeenMs <= maxAgeMs }
    }

    fun extractNormalizedId(rawId: String): String {
        val trimmed = rawId.trim()
        return if (trimmed.startsWith("Sensei_") && "_" in trimmed.removePrefix("Sensei_")) {
            trimmed.substringAfterLast('_')
        } else {
            trimmed
        }
    }
}

object TransferEngineUtils {
    fun formatCrc32Hex(crc: CRC32): String = formatCrc32Hex(crc.value)

    fun formatCrc32Hex(value: Long): String =
        String.format(Locale.US, "%08x", value and 0xFFFFFFFFL)

    fun retryDelayMs(attempt: Int): Long = when (attempt) {
        1 -> 350L
        2 -> 800L
        else -> 1_600L
    }

    /**
     * Generates a collision-free entry name inside a streaming ZIP archive.
     */
    fun uniqueZipEntryName(rawName: String, usedNames: MutableSet<String>): String {
        val base = rawName.ifBlank { "file" }
        if (usedNames.add(base)) return base
        val dot = base.lastIndexOf('.')
        var n = 2
        while (n < 500) {
            val candidate = if (dot > 0) {
                "${base.substring(0, dot)} ($n)${base.substring(dot)}"
            } else {
                "$base ($n)"
            }
            if (usedNames.add(candidate)) return candidate
            n++
        }
        val fallback = "${base}_${System.currentTimeMillis()}"
        usedNames.add(fallback)
        return fallback
    }

    /**
     * Generates sibling RFC1918 `/24` IPv4 candidates (`.1..254` minus [localIp]),
     * prioritizing the gateway (`.1`) and nearest host offsets for fast LAN/hotspot discovery
     * on routers that block UDP broadcast or mDNS multicast.
     */
    fun buildSubnetProbeHosts(localIp: String?): List<String> {
        if (localIp.isNullOrBlank()) return emptyList()
        val parts = localIp.trim().split('.')
        if (parts.size != 4) return emptyList()
        val octets = parts.map { it.toIntOrNull() ?: return emptyList() }
        if (octets.any { it !in 0..255 }) return emptyList()
        val isPrivate = octets[0] == 10 ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 172 && octets[1] in 16..31)
        if (!isPrivate) return emptyList()

        val prefix = "${octets[0]}.${octets[1]}.${octets[2]}"
        val selfHost = octets[3]
        return (1..254)
            .filter { it != selfHost }
            .sortedBy { host ->
                if (host == 1) -1 else kotlin.math.abs(host - selfHost)
            }
            .map { "$prefix.$it" }
    }
}
