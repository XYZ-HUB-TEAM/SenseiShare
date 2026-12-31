package com.senseishare.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.senseishare.app.BuildConfig
import com.senseishare.app.model.SharedFileItem
import java.io.File

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val versionName: String,
    val apkPath: String,
    val sizeBytes: Long,
    val isSplitApk: Boolean
) {
    val fileName: String get() = AppExtractor.buildApkFileName(label, versionName)
}

/**
 * Offline installed-app `.apk` extractor using launcher `<queries>` (no broad QUERY_ALL_PACKAGES needed).
 */
object AppExtractor {

    const val APK_MIME = "application/vnd.android.package-archive"

    fun buildApkFileName(label: String, versionName: String): String {
        val cleanLabel = FormatUtils.sanitizeFileName(label)
            .replace(" ", "_")
            .ifBlank { "app" }
        val cleanVer = versionName.trim()
            .replace(Regex("""[^a-zA-Z0-9._-]"""), "")
            .take(18)
        return if (cleanVer.isNotBlank()) "${cleanLabel}_v$cleanVer.apk" else "$cleanLabel.apk"
    }

    fun listUserApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val seen = mutableSetOf<String>()
        val result = mutableListOf<InstalledAppInfo>()

        for (ri in resolved) {
            val ai = ri.activityInfo?.applicationInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (!seen.add(pkg)) continue
            val apkPath = ai.publicSourceDir ?: ai.sourceDir ?: continue
            val file = File(apkPath)
            if (!file.exists() || !file.canRead()) continue
            val label = try {
                ri.loadLabel(pm).toString().trim().ifBlank { pkg }
            } catch (_: Exception) {
                pkg
            }
            val ver = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L)).versionName.orEmpty()
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0).versionName.orEmpty()
                }
            } catch (_: Exception) {
                ""
            }
            val isSplit = !ai.splitSourceDirs.isNullOrEmpty()
            result.add(
                InstalledAppInfo(
                    packageName = pkg,
                    label = label,
                    versionName = ver,
                    apkPath = apkPath,
                    sizeBytes = file.length(),
                    isSplitApk = isSplit
                )
            )
        }

        return result.sortedWith(
            compareByDescending<InstalledAppInfo> { it.packageName == context.packageName }
                .thenBy { it.label.lowercase() }
        )
    }

    fun toSharedFileItem(app: InstalledAppInfo): SharedFileItem = SharedFileItem(
        uriString = Uri.fromFile(File(app.apkPath)).toString(),
        name = app.fileName,
        sizeBytes = app.sizeBytes,
        mimeType = APK_MIME
    )

    /** Extracts Sensei Share's own APK so users can beam the app to a friend completely offline. */
    fun getSelfApkItem(context: Context): SharedFileItem? {
        return try {
            val ai = context.applicationInfo
            val path = ai.publicSourceDir ?: ai.sourceDir ?: return null
            val file = File(path)
            if (!file.exists() || !file.canRead()) return null
            SharedFileItem(
                uriString = Uri.fromFile(file).toString(),
                name = "SenseiShare-v${BuildConfig.VERSION_NAME}.apk",
                sizeBytes = file.length(),
                mimeType = APK_MIME
            )
        } catch (_: Exception) {
            null
        }
    }
}
