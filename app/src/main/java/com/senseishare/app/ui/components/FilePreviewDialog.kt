package com.senseishare.app.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import com.senseishare.app.data.ApkSafetyInspector
import com.senseishare.app.data.ApkSafetyReport
import com.senseishare.app.data.ApkSignatureStatus
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.theme.SenseiColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class PreviewTarget(
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val uriString: String?,
    val subtitle: String? = null
)

private sealed interface LoadedPreview {
    data object Loading : LoadedPreview
    data class ImagePreview(val bitmap: Bitmap, val width: Int, val height: Int) : LoadedPreview
    data class TextPreview(val text: String, val truncated: Boolean) : LoadedPreview
    data class ApkPreview(
        val appLabel: String,
        val packageName: String,
        val versionName: String,
        val icon: Bitmap?,
        val safety: ApkSafetyReport
    ) : LoadedPreview
    data object Generic : LoadedPreview
}

/**
 * In-app obsidian quick file previewer supporting images, text/code snippets,
 * APK package inspection, video thumbnail launch, and generic file cards.
 */
@Composable
fun FilePreviewDialog(
    target: PreviewTarget?,
    onOpenExternal: (PreviewTarget) -> Unit,
    onResend: ((PreviewTarget) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    AnimatedVisibility(
        visible = target != null,
        enter = fadeIn(tween(180)) + scaleIn(
            initialScale = 0.93f,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f)
        ),
        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.95f)
    ) {
        val item = target ?: return@AnimatedVisibility
        val isVideo = item.mimeType.startsWith("video/")
        val isAudio = item.mimeType.startsWith("audio/")

        val preview by produceState<LoadedPreview>(initialValue = LoadedPreview.Loading, key1 = item.uriString, key2 = item.name) {
            value = withContext(Dispatchers.IO) {
                loadPreviewData(context, item)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(horizontal = 18.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(SenseiColors.Carbon)
                    .border(1.dp, SenseiColors.HairlineBright, RoundedCornerShape(28.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "QUICK PREVIEW",
                            color = SenseiColors.Pewter,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.5.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.name,
                            color = SenseiColors.Titanium,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildList {
                                add(FormatUtils.formatBytes(item.sizeBytes))
                                add(FormatUtils.fileCategoryLabel(item.mimeType, item.name))
                                item.subtitle?.takeIf { it.isNotBlank() }?.let(this::add)
                            }.joinToString("  •  "),
                            color = SenseiColors.Ash,
                            fontSize = 11.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(SenseiColors.Graphite)
                            .border(0.8.dp, SenseiColors.Hairline, CircleShape)
                            .senseiBounceClick { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close preview",
                            tint = SenseiColors.Silver,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Content stage
                when (val loaded = preview) {
                    LoadedPreview.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(SenseiColors.Graphite),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Loading preview…",
                                color = SenseiColors.Pewter,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    is LoadedPreview.ImagePreview -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 180.dp, max = 360.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF0A0A0D))
                                    .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(18.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = loaded.bitmap.asImageBitmap(),
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (loaded.width > 0 && loaded.height > 0) {
                                Text(
                                    text = "Resolution: ${loaded.width} × ${loaded.height} px",
                                    color = SenseiColors.Pewter,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    is LoadedPreview.TextPreview -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp, max = 300.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF0C0C10))
                                    .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(16.dp))
                                    .verticalScroll(rememberScrollState())
                                    .padding(14.dp)
                            ) {
                                Text(
                                    text = loaded.text.ifBlank { "(Empty file)" },
                                    color = SenseiColors.Silver,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 16.sp
                                )
                            }
                            if (loaded.truncated) {
                                Text(
                                    text = "Showing first 32 KB — tap Open to view the full file",
                                    color = SenseiColors.Pewter,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }

                    is LoadedPreview.ApkPreview -> {
                        val safety = loaded.safety
                        val (badgeColor, badgeBg, badgeText, badgeIcon) = when (safety.signatureStatus) {
                            ApkSignatureStatus.MATCHES_INSTALLED -> listOf(
                                SenseiColors.StatusReady,
                                SenseiColors.StatusReady.copy(alpha = 0.14f),
                                "SIGNATURE MATCHES INSTALLED APP",
                                Icons.Rounded.VerifiedUser
                            )
                            ApkSignatureStatus.MISMATCH -> listOf(
                                Color(0xFFFCA5A5),
                                Color(0x28EF4444),
                                "WARNING: SIGNATURE MISMATCH",
                                Icons.Rounded.WarningAmber
                            )
                            ApkSignatureStatus.UNSIGNED -> listOf(
                                Color(0xFFFBBF24),
                                Color(0x22F59E0B),
                                "NO SIGNING CERTIFICATE FOUND",
                                Icons.Rounded.WarningAmber
                            )
                            ApkSignatureStatus.NOT_INSTALLED -> listOf(
                                SenseiColors.Silver,
                                Color(0xFF1F222C),
                                "NEW APP • NOT INSTALLED",
                                Icons.Rounded.Shield
                            )
                        }
                        @Suppress("UNCHECKED_CAST")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(SenseiColors.Graphite)
                                .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(18.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(SenseiColors.Charcoal)
                                        .border(0.75.dp, SenseiColors.HairlineBright, RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (loaded.icon != null) {
                                        Image(
                                            bitmap = loaded.icon.asImageBitmap(),
                                            contentDescription = loaded.appLabel,
                                            modifier = Modifier.size(42.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Android,
                                            contentDescription = null,
                                            tint = SenseiColors.StatusReady,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = loaded.appLabel,
                                        color = SenseiColors.Titanium,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = loaded.packageName,
                                        color = SenseiColors.Pewter,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Version ${loaded.versionName}  •  ${FormatUtils.formatBytes(item.sizeBytes)}",
                                        color = SenseiColors.StatusReady,
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }

                            // Signature verification banner
                            val sigTint = badgeColor as Color
                            val sigBg = badgeBg as Color
                            val sigIcon = badgeIcon as androidx.compose.ui.graphics.vector.ImageVector
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(sigBg)
                                    .border(0.75.dp, sigTint.copy(alpha = 0.4f), RoundedCornerShape(11.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Icon(
                                    imageVector = sigIcon,
                                    contentDescription = null,
                                    tint = sigTint,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = badgeText as String,
                                    color = sigTint,
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp
                                )
                            }

                            // Stats row: Permissions + Signer hash
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "PERMISSIONS: ${safety.totalPermissions}",
                                    color = SenseiColors.Silver,
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                if (safety.signerSha256Short != null) {
                                    Text(
                                        text = "SHA-256 ${safety.signerSha256Short}",
                                        color = SenseiColors.Pewter,
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }

                            // Sensitive permission tags
                            if (safety.sensitiveLabels.isNotEmpty()) {
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    safety.sensitiveLabels.forEach { label ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(Color(0x20F59E0B))
                                                .border(0.65.dp, Color(0x55F59E0B), RoundedCornerShape(7.dp))
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                color = Color(0xFFFCD34D),
                                                fontSize = 9.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = "No sensitive permissions requested",
                                    color = SenseiColors.StatusReady.copy(alpha = 0.9f),
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }

                    LoadedPreview.Generic -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(SenseiColors.Graphite)
                                .border(0.8.dp, SenseiColors.Hairline, RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isVideo) {
                                MediaThumbnail(
                                    uriString = item.uriString,
                                    mimeType = item.mimeType,
                                    fileName = item.name,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Videocam,
                                        contentDescription = null,
                                        tint = SenseiColors.Silver,
                                        modifier = Modifier.size(44.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .border(1.dp, SenseiColors.Titanium, CircleShape)
                                        .senseiBounceClick { onOpenExternal(item) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play video",
                                        tint = SenseiColors.Titanium,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = when {
                                            isAudio -> Icons.Rounded.MusicNote
                                            item.name.endsWith(".apk", ignoreCase = true) -> Icons.Rounded.Android
                                            else -> Icons.Rounded.Description
                                        },
                                        contentDescription = null,
                                        tint = SenseiColors.Silver,
                                        modifier = Modifier.size(42.dp)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = item.mimeType.ifBlank { "application/octet-stream" },
                                        color = SenseiColors.Pewter,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }

                // Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (onResend != null && !item.uriString.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(SenseiColors.Graphite)
                                .border(0.9.dp, SenseiColors.HairlineBright, RoundedCornerShape(14.dp))
                                .senseiBounceClick {
                                    onDismiss()
                                    onResend(item)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Send,
                                    contentDescription = null,
                                    tint = SenseiColors.Titanium,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "RESEND",
                                    color = SenseiColors.Titanium,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (!item.uriString.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .weight(1.2f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(SenseiColors.Titanium)
                                .senseiBounceClick {
                                    onDismiss()
                                    onOpenExternal(item)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = SenseiColors.Obsidian,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isVideo) "PLAY" else "OPEN",
                                    color = SenseiColors.Obsidian,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val TEXT_EXTENSIONS = setOf(
    "txt", "md", "json", "xml", "csv", "log", "kt", "java", "py", "js", "ts",
    "html", "css", "yml", "yaml", "toml", "ini", "sh", "sql", "c", "cpp", "h"
)

private fun loadPreviewData(context: Context, item: PreviewTarget): LoadedPreview {
    val uriStr = item.uriString ?: return LoadedPreview.Generic
    val uri = try { Uri.parse(uriStr) } catch (_: Exception) { return LoadedPreview.Generic }
    val ext = item.name.substringAfterLast('.', "").lowercase()

    // 1. Image preview (downsampled safely)
    if (item.mimeType.startsWith("image/")) {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val maxDim = 1080
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            if (bmp != null) {
                LoadedPreview.ImagePreview(bmp, bounds.outWidth, bounds.outHeight)
            } else {
                LoadedPreview.Generic
            }
        } catch (_: Exception) {
            LoadedPreview.Generic
        }
    }

    // 2. Text / Code preview (first 32 KB)
    if (item.mimeType.startsWith("text/") ||
        item.mimeType == "application/json" ||
        item.mimeType == "application/xml" ||
        ext in TEXT_EXTENSIONS
    ) {
        return try {
            val limit = 32 * 1024
            val buf = ByteArray(limit + 1)
            val read = context.contentResolver.openInputStream(uri)?.use { it.read(buf) } ?: 0
            if (read <= 0) return LoadedPreview.TextPreview("", false)
            val truncated = read > limit
            val text = String(buf, 0, minOf(read, limit), Charsets.UTF_8)
            LoadedPreview.TextPreview(text, truncated)
        } catch (_: Exception) {
            LoadedPreview.Generic
        }
    }

    // 3. APK package info preview
    if (ext == "apk" || item.mimeType == "application/vnd.android.package-archive") {
        var tempFile: File? = null
        return try {
            val cacheDir = File(context.cacheDir, "preview_apk").apply { mkdirs() }
            tempFile = File(cacheDir, "inspect.apk")
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tempFile).use { out ->
                    inp.copyTo(out)
                }
            }
            val pm = context.packageManager
            val pkgInfoNullable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    tempFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES).toLong()
                    )
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(
                    tempFile.absolutePath,
                    PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(
                    tempFile.absolutePath,
                    PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNATURES
                )
            }
            val pkgInfo = pkgInfoNullable ?: return LoadedPreview.Generic
            pkgInfo.applicationInfo?.apply {
                sourceDir = tempFile.absolutePath
                publicSourceDir = tempFile.absolutePath
            }
            val label = pkgInfo.applicationInfo?.let { pm.getApplicationLabel(it).toString() } ?: item.name
            val iconBmp = try {
                pkgInfo.applicationInfo?.let { MediaThumbnailCache.drawableToBitmap(pm.getApplicationIcon(it), 128) }
            } catch (_: Exception) {
                null
            }
            val safety = ApkSafetyInspector.inspect(pm, pkgInfo)
            LoadedPreview.ApkPreview(
                appLabel = label,
                packageName = pkgInfo.packageName ?: "unknown",
                versionName = pkgInfo.versionName ?: "?",
                icon = iconBmp,
                safety = safety
            )
        } catch (_: Exception) {
            LoadedPreview.Generic
        } finally {
            try { tempFile?.delete() } catch (_: Exception) {}
        }
    }

    return LoadedPreview.Generic
}
