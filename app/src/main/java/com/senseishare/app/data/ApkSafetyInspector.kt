package com.senseishare.app.data

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

enum class ApkSignatureStatus {
    MATCHES_INSTALLED,
    MISMATCH,
    NOT_INSTALLED,
    UNSIGNED
}

data class ApkSafetyReport(
    val totalPermissions: Int,
    val sensitiveLabels: List<String>,
    val signerSha256Short: String?,
    val signatureStatus: ApkSignatureStatus
)

/**
 * Pure inspection helpers for APK Safety Inspector (#33) so permission classification
 * and signature verification can be unit-tested independently of Android UI.
 */
object ApkSafetyInspector {

    private val SENSITIVE_MAP: List<Pair<String, String>> = listOf(
        "android.permission.CAMERA" to "Camera",
        "android.permission.RECORD_AUDIO" to "Microphone",
        "android.permission.READ_CONTACTS" to "Contacts",
        "android.permission.WRITE_CONTACTS" to "Contacts",
        "android.permission.READ_SMS" to "SMS",
        "android.permission.SEND_SMS" to "SMS",
        "android.permission.RECEIVE_SMS" to "SMS",
        "android.permission.READ_CALL_LOG" to "Call Log",
        "android.permission.CALL_PHONE" to "Phone Calls",
        "android.permission.READ_PHONE_STATE" to "Phone State",
        "android.permission.ACCESS_FINE_LOCATION" to "Location",
        "android.permission.ACCESS_COARSE_LOCATION" to "Location",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "Bg Location",
        "android.permission.MANAGE_EXTERNAL_STORAGE" to "All Files",
        "android.permission.READ_EXTERNAL_STORAGE" to "Storage",
        "android.permission.WRITE_EXTERNAL_STORAGE" to "Storage",
        "android.permission.SYSTEM_ALERT_WINDOW" to "Overlay",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "Install APKs",
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to "Accessibility",
        "android.permission.QUERY_ALL_PACKAGES" to "All Apps"
    )

    fun classifyPermissions(requestedPermissions: Array<String>?): Pair<Int, List<String>> {
        if (requestedPermissions.isNullOrEmpty()) return 0 to emptyList()
        val sensitive = LinkedHashSet<String>()
        for (perm in requestedPermissions) {
            for ((key, label) in SENSITIVE_MAP) {
                if (perm.equals(key, ignoreCase = true)) {
                    sensitive.add(label)
                }
            }
        }
        return requestedPermissions.size to sensitive.toList()
    }

    fun compareSignatures(
        archiveDigests: Set<String>,
        installedDigests: Set<String>?
    ): ApkSignatureStatus {
        if (archiveDigests.isEmpty()) return ApkSignatureStatus.UNSIGNED
        if (installedDigests == null) return ApkSignatureStatus.NOT_INSTALLED
        if (installedDigests.isEmpty()) return ApkSignatureStatus.NOT_INSTALLED
        return if (archiveDigests.intersect(installedDigests).isNotEmpty()) {
            ApkSignatureStatus.MATCHES_INSTALLED
        } else {
            ApkSignatureStatus.MISMATCH
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun shortenDigest(hex: String): String {
        val clean = hex.lowercase().trim()
        if (clean.length <= 16) return clean.uppercase()
        return "${clean.take(8).uppercase()}…${clean.takeLast(8).uppercase()}"
    }

    fun extractCertDigests(info: PackageInfo): Set<String> {
        val digests = LinkedHashSet<String>()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = info.signingInfo
                if (signingInfo != null) {
                    val sigs = if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners
                    } else {
                        signingInfo.signingCertificateHistory
                    }
                    sigs?.forEach { sig -> digests.add(sha256Hex(sig.toByteArray())) }
                }
            } else {
                @Suppress("DEPRECATION")
                info.signatures?.forEach { sig -> digests.add(sha256Hex(sig.toByteArray())) }
            }
        } catch (_: Exception) {
        }
        return digests
    }

    fun inspect(pm: PackageManager, archiveInfo: PackageInfo): ApkSafetyReport {
        val (count, sensitive) = classifyPermissions(archiveInfo.requestedPermissions)
        val archiveDigests = extractCertDigests(archiveInfo)
        val installedDigests: Set<String>? = try {
            val pkgName = archiveInfo.packageName
            if (pkgName.isNullOrBlank()) {
                null
            } else {
                val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkgName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
                }
                extractCertDigests(installedInfo)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: Exception) {
            null
        }

        return ApkSafetyReport(
            totalPermissions = count,
            sensitiveLabels = sensitive,
            signerSha256Short = archiveDigests.firstOrNull()?.let(::shortenDigest),
            signatureStatus = compareSignatures(archiveDigests, installedDigests)
        )
    }
}
