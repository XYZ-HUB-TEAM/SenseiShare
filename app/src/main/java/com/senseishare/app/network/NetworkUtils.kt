package com.senseishare.app.network

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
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
import java.net.Inet4Address
import java.net.NetworkInterface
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
            n.startsWith("v4-")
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
     * Resolves the best local IPv4 address, filtering out cellular/VPN interfaces and
     * prioritizing Wi-Fi (`wlan*`) or Hotspot (`ap*`/`swlan*`) RFC1918 addresses.
     */
    fun getLocalIpAddress(preferHotspot: Boolean = false): String? {
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback && !isIgnoredInterface(it.name) }

            val priorityOrder = if (preferHotspot) {
                listOf("ap", "swlan", "softap", "wlan1", "wlan", "eth")
            } else {
                listOf("wlan0", "wlan", "eth", "ap", "swlan", "softap")
            }

            val scored = interfaces.flatMap { iface ->
                val n = iface.name.lowercase()
                val ifaceScore = priorityOrder.indexOfFirst { n.startsWith(it) }.let {
                    if (it == -1) 50 else it
                }
                Collections.list(iface.inetAddresses)
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .map { addr ->
                        val privateBonus = if (isPrivateLanIpv4(addr)) 0 else 20
                        Triple(ifaceScore + privateBonus, n, addr.hostAddress ?: "")
                    }
            }.filter { it.third.isNotBlank() }

            scored.minByOrNull { it.first }?.third
        } catch (_: Exception) {
            null
        }
    }

    fun getBroadcastAddress(): String {
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback && !isIgnoredInterface(it.name) }
            for (iface in interfaces) {
                for (addr in iface.interfaceAddresses) {
                    val bcast = addr.broadcast
                    if (bcast is Inet4Address) {
                        return bcast.hostAddress ?: "255.255.255.255"
                    }
                }
            }
            "255.255.255.255"
        } catch (_: Exception) {
            "255.255.255.255"
        }
    }

    fun isConnectedToWifi(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } catch (_: Exception) {
            false
        }
    }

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
