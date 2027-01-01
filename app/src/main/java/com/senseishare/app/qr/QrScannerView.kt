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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Live CameraX + ZXing QR viewfinder with stride-safe YUV decoding, GlobalHistogram fallback,
 * tap-to-focus, auto re-arm cooldown, crash-safe scan-lock animation, laser beam, and torch toggle.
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
    val currentOnQrDetected by rememberUpdatedState(onQrDetected)
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewUseCase by remember { mutableStateOf<Preview?>(null) }
    var analysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var lockedCode by remember { mutableStateOf<String?>(null) }

    val lastScanMs = remember { AtomicLong(0L) }
    val lastCode = remember { AtomicReference("") }
    val pausedFlag = remember { AtomicBoolean(scanPaused) }
    val lockedFlag = remember { AtomicBoolean(false) }
    val disposedFlag = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }

    val lockProgress = remember { Animatable(0f) }
    val pulseProgress = remember { Animatable(0f) }
    val checkProgress = remember { Animatable(0f) }

    LaunchedEffect(scanPaused) {
        pausedFlag.set(scanPaused)
        if (!scanPaused && lockedCode != null) {
            lockedCode = null
            lockedFlag.set(false)
            lockProgress.snapTo(0f)
            pulseProgress.snapTo(0f)
            checkProgress.snapTo(0f)
        }
    }

    LaunchedEffect(resetKey) {
        lastScanMs.set(0L)
        lastCode.set("")
        lockedCode = null
        lockedFlag.set(false)
        lockProgress.snapTo(0f)
        pulseProgress.snapTo(0f)
        checkProgress.snapTo(0f)
    }

    // Play a crisp lock-on sequence when a QR is decoded before invoking onQrDetected
    LaunchedEffect(lockedCode) {
        val code = lockedCode ?: return@LaunchedEffect
        var delivered = false
        try {
            lockProgress.snapTo(0f)
            pulseProgress.snapTo(0f)
            checkProgress.snapTo(0f)
            coroutineScope {
                launch {
                    lockProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 240, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))
                    )
                }
                launch {
                    pulseProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 480, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))
                    )
                }
                launch {
                    delay(70L)
                    checkProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 280, easing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f))
                    )
                }
            }
            if (!disposedFlag.get()) {
                delivered = true
                try {
                    currentOnQrDetected(code)
                } catch (_: Exception) {
                }
            }
            // If parent didn't pause scanning (e.g., invalid QR toast), gracefully unlock shortly after
            delay(1100L)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (!delivered && !disposedFlag.get()) {
                try {
                    currentOnQrDetected(code)
                } catch (_: Exception) {
                }
            }
        } finally {
            if (!disposedFlag.get() && !pausedFlag.get() && lockedCode == code) {
                lockedCode = null
                lockedFlag.set(false)
                lockProgress.snapTo(0f)
                pulseProgress.snapTo(0f)
                checkProgress.snapTo(0f)
            }
        }
    }

    // Automatically forget the last rejected code so the user can re-scan smoothly
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            val prev = lastScanMs.get()
            if (prev > 0L && System.currentTimeMillis() - prev > 2600L) {
                lastCode.set("")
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
        disposedFlag.set(false)
        onDispose {
            disposedFlag.set(true)
            try {
                analysisUseCase?.clearAnalyzer()
            } catch (_: Exception) {
            }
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
            try {
                executor.shutdown()
            } catch (_: Exception) {
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(SenseiColors.Carbon)
            .border(
                width = if (lockedCode != null) 1.5.dp else 1.dp,
                color = if (lockedCode != null) SenseiColors.StatusReady.copy(alpha = 0.72f) else SenseiColors.Hairline,
                shape = RoundedCornerShape(28.dp)
            )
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
                    if (disposedFlag.get() || lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) {
                        return@addListener
                    }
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
                                        if (disposedFlag.get() || pausedFlag.get() || lockedFlag.get()) return@ZxingQrAnalyzer
                                        val now = System.currentTimeMillis()
                                        val prev = lastScanMs.get()
                                        if (code == lastCode.get() && now - prev < 2600L) return@ZxingQrAnalyzer
                                        if (now - prev < 1400L) return@ZxingQrAnalyzer
                                        if (!lockedFlag.compareAndSet(false, true)) return@ZxingQrAnalyzer
                                        lastCode.set(code)
                                        lastScanMs.set(now)
                                        // Always trigger haptics & Compose state updates on the main thread
                                        ContextCompat.getMainExecutor(ctx).execute {
                                            if (disposedFlag.get()) return@execute
                                            try {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            } catch (_: Exception) {
                                            }
                                            lockedCode = code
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

        // Crisp metallic corner brackets + moving laser scan line + scan-lock shockwave animation
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension
            if (minDim <= 2f) return@Canvas
            val lockP = lockProgress.value.coerceIn(0f, 1f)
            val pulseP = pulseProgress.value.coerceIn(0f, 1f)
            val baseFrame = minDim * 0.68f
            // Brackets snap inward smoothly on QR lock
            val frameSize = (baseFrame * (1f - 0.14f * lockP)).coerceAtLeast(1f)
            val left = (size.width - frameSize) / 2f
            val top = (size.height - frameSize) / 2f
            val right = left + frameSize
            val bottom = top + frameSize
            val corner = frameSize * (0.16f + 0.08f * lockP)
            val stroke = (3f + 1.2f * lockP).dp.toPx().coerceAtLeast(1f)

            // Soft dark dim when QR locks so the checkmark & pulse stand out cleanly
            if (lockP > 0.01f) {
                drawRect(color = Color.Black.copy(alpha = 0.42f * lockP))
                // Expanding emerald shockwave ring
                if (pulseP > 0.01f && pulseP < 0.99f) {
                    val ringRadius = ((frameSize * 0.28f) + (frameSize * 0.52f) * pulseP).coerceAtLeast(1f)
                    drawCircle(
                        color = SenseiColors.StatusReady.copy(alpha = (1f - pulseP) * 0.7f),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = (3.5f * (1f - pulseP) + 0.5f).dp.toPx().coerceAtLeast(0.5f))
                    )
                    drawCircle(
                        color = SenseiColors.Titanium.copy(alpha = (1f - pulseP) * 0.35f),
                        radius = (ringRadius * 0.78f).coerceAtLeast(1f),
                        center = center,
                        style = Stroke(width = (1.5f * (1f - pulseP) + 0.4f).dp.toPx().coerceAtLeast(0.5f))
                    )
                }
                // Soft emerald corner glow wash (guard radius > 0 for Android RadialGradient)
                val glowRadius = (frameSize * 0.75f).coerceAtLeast(2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            SenseiColors.StatusReady.copy(alpha = 0.20f * lockP),
                            Color.Transparent
                        ),
                        center = center,
                        radius = glowRadius
                    ),
                    radius = glowRadius,
                    center = center
                )
            }

            val bracketColor = lerp(SenseiColors.Titanium, SenseiColors.StatusReady, lockP)
            if (lockP > 0.01f) {
                val glowColor = SenseiColors.StatusReady.copy(alpha = 0.30f * lockP)
                val glowW = stroke * 2.4f
                drawLine(glowColor, Offset(left, top + corner), Offset(left, top), glowW, StrokeCap.Round)
                drawLine(glowColor, Offset(left, top), Offset(left + corner, top), glowW, StrokeCap.Round)
                drawLine(glowColor, Offset(right - corner, top), Offset(right, top), glowW, StrokeCap.Round)
                drawLine(glowColor, Offset(right, top), Offset(right, top + corner), glowW, StrokeCap.Round)
                drawLine(glowColor, Offset(left, bottom - corner), Offset(left, bottom), glowW, StrokeCap.Round)
                drawLine(glowColor, Offset(left, bottom), Offset(left + corner, bottom), glowW, StrokeCap.Round)
                drawLine(glowColor, Offset(right - corner, bottom), Offset(right, bottom), glowW, StrokeCap.Round)
                drawLine(glowColor, Offset(right, bottom - corner), Offset(right, bottom), glowW, StrokeCap.Round)
            }

            drawLine(bracketColor, Offset(left, top + corner), Offset(left, top), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(left, top), Offset(left + corner, top), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right - corner, top), Offset(right, top), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right, top), Offset(right, top + corner), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(left, bottom - corner), Offset(left, bottom), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(left, bottom), Offset(left + corner, bottom), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right - corner, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(right, bottom - corner), Offset(right, bottom), stroke, StrokeCap.Round)

            // Hide laser beam smoothly as soon as a QR locks
            val beamAlpha = (1f - lockP * 1.4f).coerceIn(0f, 1f)
            if (beamAlpha > 0.01f && frameSize > 24.dp.toPx() && right > left + 1f) {
                val laserY = top + frameSize * beamPosState.value
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.22f * beamAlpha),
                            Color.Transparent
                        ),
                        startY = laserY - 18.dp.toPx(),
                        endY = laserY + 18.dp.toPx()
                    ),
                    topLeft = Offset(left + 8.dp.toPx(), laserY - 18.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size((frameSize - 16.dp.toPx()).coerceAtLeast(1f), 36.dp.toPx())
                )
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            SenseiColors.Titanium.copy(alpha = beamAlpha),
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
        }

        // Centered QR Locked checkmark disc + pill
        AnimatedVisibility(
            visible = lockedCode != null,
            enter = fadeIn(tween(150)) + scaleIn(
                initialScale = 0.65f,
                animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f)
            ),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(Color(0xE60B0F0D))
                        .border(1.8.dp, SenseiColors.StatusReady, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(34.dp)) {
                        val p = checkProgress.value.coerceIn(0f, 1f)
                        val start = Offset(size.width * 0.16f, size.height * 0.52f)
                        val mid = Offset(size.width * 0.40f, size.height * 0.76f)
                        val end = Offset(size.width * 0.84f, size.height * 0.24f)
                        val path = Path().apply {
                            moveTo(start.x, start.y)
                            val p1 = (p * 2f).coerceIn(0f, 1f)
                            lineTo(
                                start.x + (mid.x - start.x) * p1,
                                start.y + (mid.y - start.y) * p1
                            )
                            if (p > 0.5f) {
                                val p2 = ((p - 0.5f) * 2f).coerceIn(0f, 1f)
                                lineTo(
                                    mid.x + (end.x - mid.x) * p2,
                                    mid.y + (end.y - mid.y) * p2
                                )
                            }
                        }
                        drawPath(
                            path = path,
                            color = SenseiColors.StatusReady,
                            style = Stroke(width = 3.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xE60B0F0D))
                        .border(1.dp, SenseiColors.StatusReady.copy(alpha = 0.65f), RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "QR LOCKED",
                        color = SenseiColors.StatusReady,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                }
            }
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
