package com.senseishare.app.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lightweight, 100% offline cached thumbnail loader for images, videos, and APK files.
 * Falls back cleanly to [fallback] for documents/ZIPs/audio or missing URIs.
 */
object MediaThumbnailCache {
    private val cache = object : LruCache<String, Bitmap>(64) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, bmp: Bitmap) { cache.put(key, bmp) }

    fun load(context: Context, uriString: String, mimeType: String, fileName: String): Bitmap? {
        val cacheKey = "$uriString|$mimeType"
        get(cacheKey)?.let { return it }

        val uri = try { Uri.parse(uriString) } catch (_: Exception) { return null }
        val lowerMime = mimeType.lowercase()
        val lowerName = fileName.lowercase()

        val isApk = lowerMime.contains("android.package-archive") || lowerName.endsWith(".apk")
        val isImage = lowerMime.startsWith("image/") ||
            lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
            lowerName.endsWith(".png") || lowerName.endsWith(".webp") || lowerName.endsWith(".gif")
        val isVideo = lowerMime.startsWith("video/") ||
            lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") ||
            lowerName.endsWith(".mov") || lowerName.endsWith(".webm")

        if (!isApk && !isImage && !isVideo) return null

        val bmp = try {
            when {
                isApk -> loadApkIcon(context, uri)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && (isImage || isVideo) -> {
                    if (uri.scheme == "content") {
                        try {
                            context.contentResolver.loadThumbnail(uri, Size(144, 144), null)
                        } catch (_: Exception) {
                            if (isImage) decodeSampledImage(context, uri) else null
                        }
                    } else if (uri.scheme == "file" && uri.path != null) {
                        val file = File(uri.path!!)
                        if (isVideo) {
                            ThumbnailUtils.createVideoThumbnail(file, Size(144, 144), null)
                        } else {
                            decodeSampledImage(context, uri)
                        }
                    } else null
                }
                isImage -> decodeSampledImage(context, uri)
                isVideo && uri.scheme == "file" && uri.path != null -> {
                    @Suppress("DEPRECATION")
                    ThumbnailUtils.createVideoThumbnail(uri.path!!, MediaStore.Images.Thumbnails.MINI_KIND)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }

        if (bmp != null) put(cacheKey, bmp)
        return bmp
    }

    private fun decodeSampledImage(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }

    private fun loadApkIcon(context: Context, uri: Uri): Bitmap? {
        val path = if (uri.scheme == "file") uri.path else null
        if (path.isNullOrBlank()) return null
        val pm = context.packageManager
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, 0)
        } ?: return null
        val ai = pkgInfo.applicationInfo ?: return null
        ai.sourceDir = path
        ai.publicSourceDir = path
        val drawable = ai.loadIcon(pm)
        return drawableToBitmap(drawable, 128)
    }

    fun drawableToBitmap(drawable: Drawable, sizePx: Int = 128): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: sizePx
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: sizePx
        val targetW = w.coerceAtMost(sizePx)
        val targetH = h.coerceAtMost(sizePx)
        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, targetW, targetH)
        drawable.draw(canvas)
        return bmp
    }
}

@Composable
fun MediaThumbnail(
    uriString: String?,
    mimeType: String,
    fileName: String,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit
) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(
        initialValue = if (uriString.isNullOrBlank()) null else MediaThumbnailCache.get("$uriString|$mimeType"),
        key1 = uriString,
        key2 = mimeType
    ) {
        if (uriString.isNullOrBlank()) {
            value = null
        } else if (value == null) {
            value = withContext(Dispatchers.IO) {
                MediaThumbnailCache.load(context, uriString, mimeType, fileName)
            }
        }
    }

    val loaded = bmp
    if (loaded != null && !loaded.isRecycled) {
        Image(
            bitmap = loaded.asImageBitmap(),
            contentDescription = fileName,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize()
        )
    } else {
        fallback()
    }
}
