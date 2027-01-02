package com.senseishare.app.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.senseishare.app.model.AppSettings
import com.senseishare.app.model.SharedFileItem
import com.senseishare.app.model.TransferHistoryRecord
import java.util.Locale
import java.util.UUID

class SenseiStore(context: Context) {
    private val prefs = context.getSharedPreferences("sensei_share_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val defaultName = buildDefaultDeviceName()
        val storedUrl = prefs.getString(KEY_WORMHOLE_URL, null)?.trim().orEmpty()
        val fallbackUrl = com.senseishare.app.BuildConfig.WORMHOLE_SERVER_URL.trim()
        val snowRaw = prefs.getString(KEY_SNOW_MODE, null)
        val snowMode = com.senseishare.app.model.SnowMode.entries.firstOrNull { it.name == snowRaw }
            ?: com.senseishare.app.model.SnowMode.CALM
        val trusted = prefs.getStringSet(KEY_TRUSTED_PEERS, emptySet())
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        val blocked = prefs.getStringSet(KEY_BLOCKED_PEERS, emptySet())
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        return AppSettings(
            deviceName = prefs.getString(KEY_DEVICE_NAME, defaultName)?.takeIf { it.isNotBlank() } ?: defaultName,
            autoAcceptSameWifi = prefs.getBoolean(KEY_AUTO_ACCEPT, false),
            autoFallbackHotspot = prefs.getBoolean(KEY_AUTO_HOTSPOT, true),
            hapticFeedback = prefs.getBoolean(KEY_HAPTICS, true),
            replaySplashOnLaunch = prefs.getBoolean(KEY_REPLAY_SPLASH, true),
            wormholeServerUrl = storedUrl.ifEmpty { fallbackUrl },
            appLockEnabled = prefs.getBoolean(KEY_APP_LOCK, false),
            snowMode = snowMode,
            motionBlurEnabled = prefs.getBoolean(KEY_MOTION_BLUR, true),
            trustedPeerNames = trusted,
            blockedPeerNames = blocked
        )
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_DEVICE_NAME, settings.deviceName.trim().ifEmpty { buildDefaultDeviceName() })
            .putBoolean(KEY_AUTO_ACCEPT, settings.autoAcceptSameWifi)
            .putBoolean(KEY_AUTO_HOTSPOT, settings.autoFallbackHotspot)
            .putBoolean(KEY_HAPTICS, settings.hapticFeedback)
            .putBoolean(KEY_REPLAY_SPLASH, settings.replaySplashOnLaunch)
            .putString(KEY_WORMHOLE_URL, settings.wormholeServerUrl.trim().trimEnd('/'))
            .putBoolean(KEY_APP_LOCK, settings.appLockEnabled)
            .putString(KEY_SNOW_MODE, settings.snowMode.name)
            .putBoolean(KEY_MOTION_BLUR, settings.motionBlurEnabled)
            .putStringSet(KEY_TRUSTED_PEERS, settings.trustedPeerNames)
            .putStringSet(KEY_BLOCKED_PEERS, settings.blockedPeerNames)
            .apply()
    }

    fun loadHistory(): List<TransferHistoryRecord> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return TransferHistoryRecord.listFromJson(raw)
    }

    fun saveHistory(records: List<TransferHistoryRecord>) {
        prefs.edit()
            .putString(KEY_HISTORY, TransferHistoryRecord.listToJson(records))
            .apply()
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString().take(8)
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun getSkippedUpdateTag(): String? =
        prefs.getString(KEY_SKIPPED_UPDATE_TAG, null)?.takeIf { it.isNotBlank() }

    fun setSkippedUpdateTag(tag: String?) {
        prefs.edit().apply {
            if (tag.isNullOrBlank()) remove(KEY_SKIPPED_UPDATE_TAG)
            else putString(KEY_SKIPPED_UPDATE_TAG, tag.trim())
        }.apply()
    }

    fun getLastUpdateCheckMs(): Long = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)

    fun setLastUpdateCheckMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, ms).apply()
    }

    fun getLastSeenVersionCode(): Int = prefs.getInt(KEY_LAST_SEEN_VERSION_CODE, -1)

    fun setLastSeenVersionCode(versionCode: Int) {
        prefs.edit().putInt(KEY_LAST_SEEN_VERSION_CODE, versionCode).apply()
    }

    companion object {
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_AUTO_ACCEPT = "auto_accept"
        private const val KEY_AUTO_HOTSPOT = "auto_hotspot"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_REPLAY_SPLASH = "replay_splash"
        private const val KEY_WORMHOLE_URL = "wormhole_server_url"
        private const val KEY_HISTORY = "history_json"
        private const val KEY_SKIPPED_UPDATE_TAG = "skipped_update_tag"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
        private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_SNOW_MODE = "snow_mode"
        private const val KEY_MOTION_BLUR = "motion_blur_enabled"
        private const val KEY_TRUSTED_PEERS = "trusted_peer_names"
        private const val KEY_BLOCKED_PEERS = "blocked_peer_names"

        fun buildDefaultDeviceName(): String {
            val model = Build.MODEL?.trim().orEmpty()
            val brand = Build.BRAND?.replaceFirstChar { it.uppercase() }.orEmpty()
            return when {
                model.isBlank() -> "Sensei Phone"
                model.startsWith(brand, ignoreCase = true) -> model
                brand.isNotBlank() -> "$brand $model"
                else -> model
            }.take(26)
        }
    }
}

object FormatUtils {
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0.0 MB/s"
        val mb = bytesPerSec / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB/s", mb)
        } else {
            String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return "--"
        if (seconds < 60L) return "${seconds}s left"
        val mins = seconds / 60L
        val secs = seconds % 60L
        return if (secs == 0L) "${mins}m left" else "${mins}m ${secs}s left"
    }

    fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60L -> "Just now"
            diffSec < 3600L -> "${diffSec / 60L}m ago"
            diffSec < 86400L -> "${diffSec / 3600L}h ago"
            else -> "${diffSec / 86400L}d ago"
        }
    }

    fun readFileItem(context: Context, uri: Uri): SharedFileItem? {
        return try {
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file_${System.currentTimeMillis()}"
            var size = 0L
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"

            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }

            if (size <= 0L) {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length >= 0L) size = afd.length
                }
            }

            SharedFileItem(
                uriString = uri.toString(),
                name = name,
                sizeBytes = size,
                mimeType = mime
            )
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .trim('.')
        return cleaned.ifEmpty { "sensei_file_${System.currentTimeMillis()}" }
    }

    fun fileCategoryLabel(mimeType: String, fileName: String): String {
        val lowerName = fileName.lowercase(Locale.US)
        return when {
            mimeType.startsWith("image/") -> "IMAGE"
            mimeType.startsWith("video/") -> "VIDEO"
            mimeType.startsWith("audio/") -> "AUDIO"
            mimeType == "application/pdf" || lowerName.endsWith(".pdf") -> "PDF"
            lowerName.endsWith(".apk") -> "APK"
            lowerName.endsWith(".zip") || lowerName.endsWith(".rar") || lowerName.endsWith(".7z") -> "ARCHIVE"
            mimeType.startsWith("text/") || lowerName.endsWith(".docx") || lowerName.endsWith(".txt") -> "DOC"
            else -> "FILE"
        }
    }
}
