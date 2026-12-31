package com.senseishare.app.network

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import com.senseishare.app.data.FormatUtils
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.Collections

object NetworkUtils {

    data class SavedFileHandle(
        val uri: Uri,
        val displayName: String,
        val outputStream: OutputStream,
        val onFinalize: (success: Boolean) -> Unit
    )

    /**
     * Holds CPU wake lock + low-latency Wi-Fi lock during active transfers so Android
     * does not throttle throughput or kill sockets when the display dims.
     */
    class TransferLocks(
        private val wakeLock: PowerManager.WakeLock?,
        private val wifiLock: WifiManager.WifiLock?
    ) {
        fun release() {
            try { if (wakeLock?.isHeld == true) wakeLock.release() } catch (_: Exception) {}
            try { if (wifiLock?.isHeld == true) wifiLock.release() } catch (_: Exception) {}
        }
    }

    fun acquireTransferLocks(context: Context): TransferLocks {
        val appCtx = context.applicationContext
        val wakeLock = try {
            val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SenseiShare::TransferWake")?.apply {
                setReferenceCounted(false)
                acquire(20 * 60 * 1000L) // safety timeout 20m
            }
        } catch (_: Exception) {
            null
        }

        val wifiLock = try {
            val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wm?.createWifiLock(mode, "SenseiShare::TransferWifi")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            null
        }

        return TransferLocks(wakeLock, wifiLock)
    }

    private fun isIgnoredInterface(name: String): Boolean {
        val n = name.lowercase()
        return n.startsWith("rmnet") ||
            n.startsWith("ccmni") ||
            n.startsWith("tun") ||
            n.startsWith("tap") ||
            n.startsWith("ppp") ||
            n.startsWith("dummy") ||
            n.startsWith("ipsec") ||
            n.startsWith("v4-") ||
            n.startsWith("clat")
    }

    private fun isLikelyHotspotInterface(name: String): Boolean {
        val n = name.lowercase()
        return n.startsWith("ap") ||
            n.startsWith("swlan") ||
            n.startsWith("softap") ||
            n.startsWith("wlan1") ||
            n.startsWith("wlan2") ||
            n.startsWith("p2p")
    }

    private fun isPrivateLanIpv4(addr: Inet4Address): Boolean {
        val bytes = addr.address
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return b0 == 10 ||
            (b0 == 192 && b1 == 168) ||
            (b0 == 172 && b1 in 16..31)
    }

    /**
     * Finds the Wi-Fi [Network] even when it has NO internet access (crucial when
     * mobile data is turned on while connected to a peer's offline hotspot/router).
     */
    fun findWifiNetwork(context: Context): Network? {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val active = cm.activeNetwork
            if (active != null && cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                return active
            }
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Opens an [HttpURLConnection] explicitly pinned to Wi-Fi when available so cellular data never hijacks LAN/hotspot URLs. */
    fun openHttpConnection(
        urlStr: String,
        context: Context,
        boundNetwork: Network? = null
    ): HttpURLConnection {
        val url = URL(urlStr)
        val net = boundNetwork ?: findWifiNetwork(context)
        return (if (net != null) {
            try {
                net.openConnection(url)
            } catch (_: Exception) {
                url.openConnection()
            }
        } else {
            url.openConnection()
        }) as HttpURLConnection
    }

    /** Returns the active Wi-Fi STA IPv4 address from ConnectivityManager (null if not connected to Wi-Fi). */
    fun getActiveWifiIpv4(context: Context): String? {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val net = findWifiNetwork(context) ?: return null
            val lp = cm.getLinkProperties(net) ?: return null
            lp.linkAddresses
                .mapNotNull { it.address as? Inet4Address }
                .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    /** Returns the IPv4 DHCP/default gateway of the given Wi-Fi/hotspot network (on hotspot, this IS the sender phone). */
    fun getGatewayIpv4(context: Context, network: Network? = null): String? {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val net = network ?: findWifiNetwork(context) ?: return null
            val lp = cm.getLinkProperties(net) ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val dhcp = lp.dhcpServerAddress
                if (dhcp is Inet4Address && !dhcp.isLoopbackAddress && !dhcp.isAnyLocalAddress) {
                    return dhcp.hostAddress
                }
            }
            lp.routes
                .mapNotNull { it.gateway as? Inet4Address }
                .firstOrNull { !it.isLoopbackAddress && !it.isAnyLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves the best local IPv4 address, filtering out cellular/VPN interfaces and
     * prioritizing Hotspot (`ap*`/`swlan*`/`softap*`/`wlan2`/`wlan1`) or Wi-Fi (`wlan0`) RFC1918 addresses.
     * Pass [excludeIp] (typically the active Wi-Fi STA IP) when looking specifically for a SoftAP IP.
     */
    fun getLocalIpAddress(preferHotspot: Boolean = false, excludeIp: String? = null): String? {
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback && !isIgnoredInterface(it.name) }

            val priorityOrder = if (preferHotspot) {
                listOf("ap", "swlan", "softap", "wlan2", "wlan1", "p2p", "wlan0", "wlan", "eth")
            } else {
                listOf("wlan0", "wlan", "eth", "ap", "swlan", "softap", "wlan2", "wlan1")
            }

            val scored = interfaces.flatMap { iface ->
                val n = iface.name.lowercase()
                val ifaceScore = priorityOrder.indexOfFirst { n.startsWith(it) }.let {
                    if (it == -1) 50 else it
                }
                Collections.list(iface.inetAddresses)
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .mapNotNull { addr ->
                        val host = addr.hostAddress ?: return@mapNotNull null
                        if (!excludeIp.isNullOrBlank() && host == excludeIp) return@mapNotNull null
                        val privateBonus = if (isPrivateLanIpv4(addr)) 0 else 20
                        Triple(ifaceScore + privateBonus, n, host)
                    }
            }.filter { it.third.isNotBlank() }

            scored.minByOrNull { it.first }?.third
        } catch (_: Exception) {
            null
        }
    }

    /** True when a SoftAP / Android Mobile Hotspot interface currently has a non-STA IPv4 address. */
    fun hasHotspotInterface(excludeWifiIp: String? = null): Boolean {
        return try {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback && !isIgnoredInterface(it.name) && isLikelyHotspotInterface(it.name) }
                .any { iface ->
                    Collections.list(iface.inetAddresses)
                        .filterIsInstance<Inet4Address>()
                        .any { addr ->
                            val host = addr.hostAddress
                            !addr.isLoopbackAddress && !addr.isLinkLocalAddress &&
                                !host.isNullOrBlank() && host != excludeWifiIp && isPrivateLanIpv4(addr)
                        }
                }
        } catch (_: Exception) {
            false
        }
    }

    /** Returns broadcast addresses for all active LAN/Wi-Fi/Hotspot interfaces plus `255.255.255.255`. */
    fun getBroadcastAddresses(): List<String> {
        val result = linkedSetOf<String>()
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback && !isIgnoredInterface(it.name) }
                .sortedByDescending {
                    val n = it.name.lowercase()
                    n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap")
                }
            for (iface in interfaces) {
                for (addr in iface.interfaceAddresses) {
                    val bcast = addr.broadcast
                    if (bcast is Inet4Address) {
                        bcast.hostAddress?.takeIf { it.isNotBlank() }?.let(result::add)
                    }
                }
            }
        } catch (_: Exception) {
        }
        result.add("255.255.255.255")
        return result.toList()
    }

    fun getBroadcastAddress(): String = getBroadcastAddresses().firstOrNull() ?: "255.255.255.255"

    fun isConnectedToWifi(context: Context): Boolean = findWifiNetwork(context) != null

    /**
     * Opens a destination output stream inside `Downloads/SenseiShare` using MediaStore on API 29+
     * and collision-safe File storage on API 26-28.
     */
    fun createDownloadHandle(
        context: Context,
        rawFileName: String,
        mimeType: String
    ): SavedFileHandle? {
        val safeName = FormatUtils.sanitizeFileName(rawFileName)
        val resolvedMime = mimeType.ifBlank { "application/octet-stream" }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, resolvedMime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SenseiShare")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            val out = resolver.openOutputStream(uri) ?: run {
                resolver.delete(uri, null, null)
                return null
            }
            SavedFileHandle(
                uri = uri,
                displayName = safeName,
                outputStream = out,
                onFinalize = { success ->
                    if (success) {
                        val done = ContentValues().apply {
                            put(MediaStore.Downloads.IS_PENDING, 0)
                        }
                        resolver.update(uri, done, null, null)
                    } else {
                        resolver.delete(uri, null, null)
                    }
                }
            )
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SenseiShare"
            )
            if (!dir.exists()) dir.mkdirs()
            var target = File(dir, safeName)
            var counter = 1
            val dotIdx = safeName.lastIndexOf('.')
            while (target.exists() && counter < 500) {
                val numbered = if (dotIdx > 0) {
                    "${safeName.substring(0, dotIdx)} ($counter)${safeName.substring(dotIdx)}"
                } else {
                    "$safeName ($counter)"
                }
                target = File(dir, numbered)
                counter++
            }
            val out = FileOutputStream(target)
            SavedFileHandle(
                uri = Uri.fromFile(target),
                displayName = target.name,
                outputStream = out,
                onFinalize = { success ->
                    if (!success) target.delete()
                }
            )
        }
    }
}
