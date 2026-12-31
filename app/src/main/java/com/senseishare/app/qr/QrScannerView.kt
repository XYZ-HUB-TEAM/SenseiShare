package com.senseishare.app.qr

import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.ui.components.senseiBounceClick
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Live CameraX + ZXing QR viewfinder with stride-safe YUV decoding, GlobalHistogram fallback,
 * tap-to-focus, auto re-arm cooldown, obsidian corner reticle, animated laser beam, and torch toggle.
 */
@Composable
fun QrScannerView(
    modifier: Modifier = Modifier,
    scanPaused: Boolean = false,
    resetKey: Int = 0,
    onQrDetected: (String) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewUseCase by remember { mutableStateOf<Preview?>(null) }
    var analysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val lastScanMs = remember { AtomicLong(0L) }
    val lastCode = remember { arrayOf("") }
    val pausedFlag = remember { AtomicBoolean(scanPaused) }
    val executor = remember { Executors.newSingleThreadExecutor() }

    LaunchedEffect(scanPaused) {
        pausedFlag.set(scanPaused)
    }

    LaunchedEffect(resetKey) {
        lastScanMs.set(0L)
        lastCode[0] = ""
    }

    // Automatically forget the last rejected code so the user can re-scan smoothly
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            val prev = lastScanMs.get()
            if (prev > 0L && System.currentTimeMillis() - prev > 2600L) {
                lastCode[0] = ""
            }
        }
    }

    val transition = rememberInfiniteTransition(label = "laserBeam")
    val beamPosState = transition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "beamPos"
    )

    DisposableEffect(Unit) {
        onDispose {
            try {
                val p = previewUseCase
                val a = analysisUseCase
                if (p != null && a != null) {
                    cameraProviderRef?.unbind(p, a)
                } else {
                    cameraProviderRef?.unbindAll()
                }
            } catch (_: Exception) {
            }
            executor.shutdown()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(SenseiColors.Carbon)
            .border(1.dp, SenseiColors.Hairline, RoundedCornerShape(28.dp))
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
                previewView.setOnTouchListener { v, event ->
                    val cam = cameraRef ?: return@setOnTouchListener false
                    if (event.action == android.view.MotionEvent.ACTION_UP) {
                        val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                            .build()
                        try {
                            cam.cameraControl.startFocusAndMetering(action)
                        } catch (_: Exception) {
                        }
                        v.performClick()
                    }
                    true
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        @Suppress("DEPRECATION")
                        val analysis = ImageAnalysis.Builder()
                            .setTargetResolution(Size(1280, 720))
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also {
                                it.setAnalyzer(
                                    executor,
                                    ZxingQrAnalyzer { code ->
                                        if (pausedFlag.get()) return@ZxingQrAnalyzer
                                        val now = System.currentTimeMillis()
                                        val prev = lastScanMs.get()
                                        if (code == lastCode[0] && now - prev < 2600L) return@ZxingQrAnalyzer
                                        if (now - prev < 1400L) return@ZxingQrAnalyzer
                                        lastCode[0] = code
                                        lastScanMs.set(now)
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        ContextCompat.getMainExecutor(ctx).execute {
                                            onQrDetected(code)
                                        }
                                    }
                                )
                            }

                        cameraProvider.unbindAll()
                        cameraProviderRef = cameraProvider
                        previewUseCase = preview
                        analysisUseCase = analysis
                        cameraRef = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                        cameraError = null
                    } catch (e: Exception) {
                        cameraError = e.message ?: "Camera unavailable on this device"
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        if (cameraError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SenseiColors.Carbon)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Camera failed to start:\n$cameraError\n\nYou can still paste the IP or link below.",
                    color = SenseiColors.Ash,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Crisp metallic corner brackets + moving laser scan line
        Canvas(modifier = Modifier.fillMaxSize()) {
            val frameSize = size.minDimension * 0.68f
            val left = (size.width - frameSize) / 2f
            val top = (size.height - frameSize) / 2f
            val right = left + frameSize
            val bottom = top + frameSize
            val corner = frameSize * 0.16f
            val stroke = 3.dp.toPx()

            val bracketColor = SenseiColors.Titanium
            drawLine(bracketColor, Offset(left, top + corner), Offset(left, top), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(left, top), Offset(left + corner, top), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right - corner, top), Offset(right, top), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right, top), Offset(right, top + corner), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(left, bottom - corner), Offset(left, bottom), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(left, bottom), Offset(left + corner, bottom), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right - corner, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right, bottom - corner), Offset(right, bottom), stroke, StrokeCap.Round)

            val laserY = top + frameSize * beamPosState.value
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.22f),
                        Color.Transparent
                    ),
                    startY = laserY - 18.dp.toPx(),
                    endY = laserY + 18.dp.toPx()
                ),
                topLeft = Offset(left + 8.dp.toPx(), laserY - 18.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(frameSize - 16.dp.toPx(), 36.dp.toPx())
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        SenseiColors.Titanium,
                        Color.Transparent
                    ),
                    startX = left,
                    endX = right
                ),
                start = Offset(left + 6.dp.toPx(), laserY),
                end = Offset(right - 6.dp.toPx(), laserY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Torch button
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(14.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(SenseiColors.Obsidian.copy(alpha = 0.72f))
                .border(1.dp, SenseiColors.HairlineBright, CircleShape)
                .senseiBounceClick {
                    torchEnabled = !torchEnabled
                    try {
                        cameraRef?.cameraControl?.enableTorch(torchEnabled)
                    } catch (_: Exception) {
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                contentDescription = "Toggle flash",
                tint = SenseiColors.Titanium,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private class ZxingQrAnalyzer(
    private val onResult: (String) -> Unit
) : ImageAnalysis.Analyzer {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8"
            )
        )
    }

    private var tightBuffer = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val w = image.width
            val h = image.height
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val buffer = plane.buffer
            buffer.rewind()

            val needed = w * h
            if (tightBuffer.size != needed) {
                tightBuffer = ByteArray(needed)
            }

            // Copy Y-plane respecting rowStride & pixelStride so rows are never skewed on real phones
            if (rowStride == w && pixelStride == 1 && buffer.remaining() >= needed) {
                buffer.get(tightBuffer, 0, needed)
            } else {
                val rowTemp = ByteArray(rowStride)
                val limit = buffer.limit()
                for (row in 0 until h) {
                    val rowStart = row * rowStride
                    if (rowStart >= limit) break
                    val len = minOf(rowStride, limit - rowStart)
                    buffer.position(rowStart)
                    buffer.get(rowTemp, 0, len)
                    val dstOffset = row * w
                    if (pixelStride == 1) {
                        System.arraycopy(rowTemp, 0, tightBuffer, dstOffset, minOf(w, len))
                    } else {
                        for (col in 0 until w) {
                            val srcIdx = col * pixelStride
                            if (srcIdx < len) {
                                tightBuffer[dstOffset + col] = rowTemp[srcIdx]
                            }
                        }
                    }
                }
            }

            val source = PlanarYUVLuminanceSource(tightBuffer, w, h, 0, 0, w, h, false)
            val text = try {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
            } catch (_: Exception) {
                reader.reset()
                // Fallback binarizer excels on bright/glary second-phone screens
                try {
                    reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text
                } catch (_: Exception) {
                    null
                }
            }
            text?.takeIf { it.isNotBlank() }?.let(onResult)
        } catch (_: Exception) {
        } finally {
            reader.reset()
            image.close()
        }
    }
}
