package com.senseishare.app.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class ChangelogItem(
    val title: String,
    val detail: String,
    val isSubItem: Boolean = false
)

data class ChangelogSection(
    val heading: String,
    val items: List<ChangelogItem>
)

data class UpdateReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val apkUrl: String,
    val expectedSizeBytes: Long,
    val publishedDate: String,
    val changelogSections: List<ChangelogSection>,
    val releasePageUrl: String
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateReleaseInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

enum class InstallLaunchResult {
    LAUNCHED,
    NEEDS_PERMISSION,
    FAILED
}

/**
 * Zero-backend GitHub Releases auto-updater with clean markdown changelog parser,
 * streaming OkHttp APK downloader, and Android FileProvider installer flow.
 */
object AppUpdater {
    const val REPO_OWNER = "SenseiRyuu"
    const val REPO_NAME = "SenseiShare"
    private const val LATEST_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val PAGES_VERSION_URL = "https://senseiryuu.github.io/$REPO_NAME/version.json"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        var primaryError: String? = null
        try {
            val req = Request.Builder()
                .url(LATEST_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "SenseiShare/$currentVersion")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    val info = if (raw.isNotBlank()) parseReleaseJson(raw) else null
                    if (info != null) {
                        return@withContext if (isNewerVersion(currentVersion, info.tagName)) {
                            UpdateCheckResult.Available(info)
                        } else {
                            UpdateCheckResult.UpToDate(currentVersion)
                        }
                    } else {
                        primaryError = "No valid release found"
                    }
                } else {
                    primaryError = "GitHub returned HTTP ${resp.code}"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            primaryError = e.message?.take(90) ?: "GitHub API unreachable"
        }

        // Fallback to zero-rate-limit static version.json hosted on GitHub Pages
        try {
            val fallbackReq = Request.Builder()
                .url(PAGES_VERSION_URL)
                .header("Accept", "application/json")
                .header("User-Agent", "SenseiShare/$currentVersion")
                .build()

            httpClient.newCall(fallbackReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error(primaryError ?: "Update server HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                val info = if (raw.isNotBlank()) parsePagesVersionJson(raw) else null
                if (info == null) {
                    return@withContext UpdateCheckResult.Error(primaryError ?: "Invalid version manifest")
                }
                return@withContext if (isNewerVersion(currentVersion, info.tagName)) {
                    UpdateCheckResult.Available(info)
                } else {
                    UpdateCheckResult.UpToDate(currentVersion)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            UpdateCheckResult.Error(primaryError ?: "Unable to check for updates")
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: UpdateReleaseInfo,
        onProgress: (downloaded: Long, total: Long, speedBps: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean up older cached APKs so cache stays small
        dir.listFiles()?.forEach { f ->
            if (f.name != "SenseiShare-${info.tagName}.apk" && f.name != "SenseiShare-${info.tagName}.apk.part") {
                try { f.delete() } catch (_: Exception) {}
            }
        }

        val finalFile = File(dir, "SenseiShare-${info.tagName}.apk")
        val partFile = File(dir, "SenseiShare-${info.tagName}.apk.part")

        val req = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "SenseiShare-Updater")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Download failed (HTTP ${resp.code})")
            }
            val body = resp.body ?: throw IllegalStateException("Empty APK download")
            val contentLength = body.contentLength().takeIf { it > 0L } ?: info.expectedSizeBytes
            var downloaded = 0L
            val startMs = System.currentTimeMillis()
            var lastEmitMs = 0L
            val buf = ByteArray(64 * 1024)

            if (partFile.exists()) partFile.delete()
            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(partFile), 64 * 1024).use { out ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buf)
                        if (read == -1) break
                        out.write(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 120L) {
                            lastEmitMs = now
                            val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.15)
                            val speed = (downloaded / elapsedSec).toLong()
                            onProgress(downloaded, contentLength.coerceAtLeast(downloaded), speed)
                        }
                    }
                    out.flush()
                }
            }
            val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.15)
            onProgress(downloaded, contentLength.coerceAtLeast(downloaded), (downloaded / elapsedSec).toLong())
        }

        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
        finalFile
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.packageManager.canRequestPackageInstalls()
            } catch (_: Exception) {
                true
            }
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                try {
                    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun installApk(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists()) return InstallLaunchResult.FAILED
        if (!canRequestPackageInstalls(context)) {
            openInstallPermissionSettings(context)
            return InstallLaunchResult.NEEDS_PERMISSION
        }
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallLaunchResult.LAUNCHED
        } catch (_: Exception) {
            InstallLaunchResult.FAILED
        }
    }

    /**
     * Parses a GitHub `/releases/latest` JSON payload into a clean [UpdateReleaseInfo].
     */
    fun parseReleaseJson(rawJson: String): UpdateReleaseInfo? {
        return try {
            val obj = JSONObject(rawJson)
            val tag = obj.optString("tag_name").trim()
            if (tag.isBlank()) return null
            val versionName = tag.removePrefix("v").removePrefix("V").trim()
            val title = obj.optString("name").trim().ifBlank { "Sensei Share $tag" }
            val body = obj.optString("body").orEmpty()
            val htmlUrl = obj.optString("html_url").ifBlank {
                "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$tag"
            }
            val publishedRaw = obj.optString("published_at").orEmpty()
            val publishedDate = publishedRaw.take(10).takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }.orEmpty()

            var assetApkUrl: String? = null
            var assetSize = 0L
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    val dl = a.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                        assetApkUrl = dl
                        assetSize = a.optLong("size", 0L)
                        break
                    }
                }
            }

            val apkUrl = assetApkUrl
                ?: extractApkUrlFromMarkdown(body)
                ?: "https://github.com/$REPO_OWNER/$REPO_NAME/raw/main/releases/SenseiShare-$tag.apk"

            val expectedSize = if (assetSize > 0L) assetSize else extractByteSizeFromMarkdown(body)

            UpdateReleaseInfo(
                tagName = tag,
                versionName = versionName,
                title = title,
                apkUrl = apkUrl,
                expectedSizeBytes = expectedSize,
                publishedDate = publishedDate,
                changelogSections = parseChangelog(body),
                releasePageUrl = htmlUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses the static zero-rate-limit `docs/version.json` manifest hosted on GitHub Pages.
     */
    fun parsePagesVersionJson(rawJson: String): UpdateReleaseInfo? {
        return try {
            val obj = JSONObject(rawJson)
            if (obj.has("tag_name")) {
                return parseReleaseJson(rawJson)
            }
            val rawTag = obj.optString("tagName").trim()
            val rawVer = obj.optString("versionName").trim()
            val tag = rawTag.ifBlank { if (rawVer.isNotBlank()) "v$rawVer" else "" }
            if (tag.isBlank()) return null
            val versionName = rawVer.ifBlank { tag.removePrefix("v").removePrefix("V").trim() }
            val title = obj.optString("title").trim().ifBlank { "Sensei Share $tag" }
            val apkUrl = obj.optString("apkUrl").trim().ifBlank {
                "https://github.com/$REPO_OWNER/$REPO_NAME/raw/main/releases/SenseiShare-$tag.apk"
            }
            val expectedSize = obj.optLong("expectedSizeBytes", 0L)
            val publishedDate = obj.optString("publishedDate").trim()
            val releasePageUrl = obj.optString("releasePageUrl").trim().ifBlank {
                "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$tag"
            }

            val sections = mutableListOf<ChangelogSection>()
            val changelogArr = obj.optJSONArray("changelog")
            if (changelogArr != null) {
                for (i in 0 until changelogArr.length()) {
                    val secObj = changelogArr.optJSONObject(i) ?: continue
                    val heading = secObj.optString("heading").trim().ifBlank { "Highlights" }
                    val itemsArr = secObj.optJSONArray("items") ?: continue
                    val items = mutableListOf<ChangelogItem>()
                    for (j in 0 until itemsArr.length()) {
                        val itemObj = itemsArr.optJSONObject(j) ?: continue
                        val itemTitle = itemObj.optString("title").trim()
                        val itemDetail = itemObj.optString("detail").trim()
                        if (itemTitle.isNotBlank() || itemDetail.isNotBlank()) {
                            items.add(ChangelogItem(title = itemTitle, detail = itemDetail))
                        }
                    }
                    if (items.isNotEmpty()) {
                        sections.add(ChangelogSection(heading, items))
                    }
                }
            }

            UpdateReleaseInfo(
                tagName = tag,
                versionName = versionName,
                title = title,
                apkUrl = apkUrl,
                expectedSizeBytes = expectedSize,
                publishedDate = publishedDate,
                changelogSections = sections,
                releasePageUrl = releasePageUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun extractApkUrlFromMarkdown(body: String): String? {
        val regex = Regex("""https://github\.com/[^\s\)"'>]+\.apk""")
        return regex.find(body)?.value
    }

    internal fun extractByteSizeFromMarkdown(body: String): Long {
        val regex = Regex("""`?([\d,]+)`?\s*bytes""", RegexOption.IGNORE_CASE)
        val match = regex.find(body) ?: return 0L
        return match.groupValues[1].replace(",", "").toLongOrNull() ?: 0L
    }

    /**
     * Converts GitHub release markdown into clean, native changelog sections with zero raw URLs or noise.
     */
    fun parseChangelog(markdown: String): List<ChangelogSection> {
        val sections = mutableListOf<ChangelogSection>()
        var currentHeading = "Highlights"
        var currentItems = mutableListOf<ChangelogItem>()

        fun flushSection() {
            val lower = currentHeading.lowercase()
            val skipSection = lower.contains("download") || lower.contains("verification") || lower.contains("checksum")
            if (!skipSection && currentItems.isNotEmpty()) {
                sections.add(ChangelogSection(currentHeading, currentItems.toList()))
            }
            currentItems = mutableListOf()
        }

        val lines = markdown.replace("\r\n", "\n").split("\n")
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank()) continue
            if (trimmed.startsWith("## ") && !trimmed.startsWith("### ")) {
                // Skip top release title banner like "## Sensei Share v1.0.14"
                continue
            }
            if (trimmed.startsWith("### ")) {
                flushSection()
                currentHeading = trimmed.removePrefix("### ").trim()
                continue
            }

            val isSub = rawLine.startsWith("  - ") || rawLine.startsWith("  * ") || rawLine.startsWith("\t- ")
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                val content = trimmed.drop(2).trim()
                // Filter pure download links
                if (content.contains(".apk)") && content.lowercase().contains("download")) continue
                val boldPair = Regex("""^\*\*(.+?)(?::)?\*\*:?\s*(.*)$""").find(content)
                if (boldPair != null) {
                    val title = cleanInlineMarkdown(boldPair.groupValues[1]).trimEnd(':')
                    val detail = cleanInlineMarkdown(boldPair.groupValues[2])
                    if (title.isNotBlank() || detail.isNotBlank()) {
                        currentItems.add(ChangelogItem(title = title, detail = detail, isSubItem = isSub))
                    }
                } else {
                    val clean = cleanInlineMarkdown(content)
                    if (clean.isNotBlank()) {
                        currentItems.add(ChangelogItem(title = "", detail = clean, isSubItem = isSub))
                    }
                }
            }
        }
        flushSection()

        if (sections.isEmpty()) {
            val fallback = markdown.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") && !it.contains("http://") && !it.contains("https://") }
                .map { ChangelogItem("", cleanInlineMarkdown(it)) }
                .take(6)
                .toList()
            if (fallback.isNotEmpty()) {
                sections.add(ChangelogSection("What's New", fallback))
            }
        }
        return sections
    }

    private fun cleanInlineMarkdown(text: String): String {
        return text
            .replace(Regex("""\[([^\]]+)\]\([^\)]+\)"""), "$1")
            .replace("**", "")
            .replace("`", "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun isNewerVersion(currentVersion: String, latestTag: String): Boolean {
        return compareVersions(latestTag, currentVersion) > 0
    }

    fun compareVersions(a: String, b: String): Int {
        val partsA = normalizeVersionParts(a)
        val partsB = normalizeVersionParts(b)
        val max = maxOf(partsA.size, partsB.size)
        for (i in 0 until max) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun normalizeVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        return cleaned.split(".")
            .mapNotNull { seg -> seg.filter { it.isDigit() }.toIntOrNull() }
            .ifEmpty { listOf(0) }
    }
}
