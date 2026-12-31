package com.senseishare.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.R
import com.senseishare.app.theme.SenseiColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private data class MistSpeck(
    val xFrac: Float,
    val startYFrac: Float,
    val radiusDp: Float,
    val alpha: Float,
    val driftSpeed: Float
)

/**
 * Refined 5.0-second Obsidian Splash Screen for Sensei Share:
 * - Soft breathing ambient charcoal spotlight + serene rising silver mist specks
 * - Precision watch-dial hairline arc & compass ticks tracing smoothly around the emblem
 * - Crisp brushed-titanium logo settling in with calm halo ripple + two subtle light sheens
 * - "Sensei Share" title + expanding hairline rule + "DIRECT • VERIFIED • OFFLINE"
 * - Three understated capability chips ("Wi-Fi LAN", "Hotspot", "ZIP & QR")
 * - Bottom slim progress bar with live glowing tip, percentage & cross-fading status text
 * - Subtle top-right "Skip" capsule (or tap anywhere) + silky-smooth dissolve onto Main Page
 */
@Composable
fun SenseiSplashScreen(
    onExitProgress: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val glowAlpha = remember { Animatable(0f) }
    val mistTime = remember { Animatable(0f) }
    val dialArc = remember { Animatable(0f) }
    val halo1 = remember { Animatable(0f) }
    val halo2 = remember { Animatable(0f) }
    val logoAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.86f) }
    val sheen1 = remember { Animatable(-0.6f) }
    val sheen2 = remember { Animatable(-0.6f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleLift = remember { Animatable(18f) }
    val dividerProgress = remember { Animatable(0f) }
    val tagAlpha = remember { Animatable(0f) }
    val chip1 = remember { Animatable(0f) }
    val chip2 = remember { Animatable(0f) }
    val chip3 = remember { Animatable(0f) }
    val barProgress = remember { Animatable(0f) }
    val footerAlpha = remember { Animatable(0f) }
    val skipAlpha = remember { Animatable(0f) }
    val exitProgress = remember { Animatable(0f) }

    var statusIndex by remember { mutableIntStateOf(0) }
    val statusSteps = remember {
        listOf(
            "Initializing local engine",
            "Preparing Wi-Fi & Hotspot radar",
            "Enabling CRC32 & Range resume",
            "Ready to drop"
        )
    }

    val mistSpecks = remember {
        List(20) { i ->
            MistSpeck(
                xFrac = 0.08f + ((i * 47) % 84) / 100f,
                startYFrac = 0.14f + ((i * 37) % 82) / 100f,
                radiusDp = 0.9f + (i % 3) * 0.55f,
                alpha = 0.08f + (i % 4) * 0.045f,
                driftSpeed = 0.12f + (i % 5) * 0.035f
            )
        }
    }

    val smoothCurve = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    LaunchedEffect(Unit) {
        onExitProgress(0f)
        coroutineScope {
            // Serene ambient drift across the entire 5 seconds
            launch {
                mistTime.animateTo(1f, tween(durationMillis = 5000, easing = LinearEasing))
            }

            // Stage 1: Soft obsidian aura + skip button + precision dial arc (0.0s - 1.5s)
            launch {
                glowAlpha.animateTo(1f, tween(durationMillis = 1000, easing = FastOutSlowInEasing))
            }
            launch {
                delay(550)
                skipAlpha.animateTo(1f, tween(durationMillis = 450))
            }
            launch {
                delay(200)
                dialArc.animateTo(1f, tween(durationMillis = 1550, easing = smoothCurve))
            }

            // Stage 2: Logo emblem settles cleanly + calm ripple halos + first light sheen
            launch {
                delay(420)
                logoAlpha.animateTo(1f, tween(durationMillis = 680, easing = smoothCurve))
            }
            launch {
                delay(420)
                logoScale.animateTo(1f, tween(durationMillis = 900, easing = smoothCurve))
            }
            launch {
                delay(780)
                halo1.animateTo(1f, tween(durationMillis = 1600, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)))
            }
            launch {
                delay(1500)
                halo2.animateTo(1f, tween(durationMillis = 1750, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)))
            }
            launch {
                delay(980)
                sheen1.animateTo(1.6f, tween(durationMillis = 920, easing = FastOutSlowInEasing))
            }
            // Second refined shimmer as engine signals ready
            launch {
                delay(3250)
                sheen2.animateTo(1.6f, tween(durationMillis = 900, easing = FastOutSlowInEasing))
            }

            // Stage 3: Typography + expanding hairline divider + tagline
            launch {
                delay(1150)
                titleAlpha.animateTo(1f, tween(durationMillis = 640, easing = smoothCurve))
            }
            launch {
                delay(1150)
                titleLift.animateTo(0f, tween(durationMillis = 720, easing = smoothCurve))
            }
            launch {
                delay(1500)
                dividerProgress.animateTo(1f, tween(durationMillis = 700, easing = smoothCurve))
            }
            launch {
                delay(1750)
                tagAlpha.animateTo(1f, tween(durationMillis = 600, easing = smoothCurve))
            }

            // Stage 4: Staggered minimalist capability chips (2.15s - 2.9s)
            launch {
                delay(2150)
                chip1.animateTo(1f, tween(durationMillis = 480, easing = smoothCurve))
            }
            launch {
                delay(2320)
                chip2.animateTo(1f, tween(durationMillis = 480, easing = smoothCurve))
            }
            launch {
                delay(2490)
                chip3.animateTo(1f, tween(durationMillis = 480, easing = smoothCurve))
            }

            // Stage 5: Bottom slim progress track & cross-fading engine boot labels (0.7s - 4.4s)
            launch {
                delay(650)
                footerAlpha.animateTo(1f, tween(durationMillis = 500))
            }
            launch {
                delay(650)
                barProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 3650, easing = CubicBezierEasing(0.32f, 0.04f, 0.24f, 1f))
                )
            }
            launch {
                delay(1800)
                statusIndex = 1
                delay(1100)
                statusIndex = 2
                delay(1000)
                statusIndex = 3
            }
        }
    }

    // Separate timeline trigger so exit begins smoothly at 4.48s (finishes right at 5.00s)
    LaunchedEffect("exitTrigger") {
        delay(4480)
        exitProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = smoothCurve)
        ) {
            onExitProgress(value)
        }
        onExitProgress(1f)
        onFinished()
    }

    val exit = exitProgress.value
    val contentAlpha = (1f - exit * 1.2f).coerceIn(0f, 1f)
    val pct = (barProgress.value * 100f).toInt().coerceIn(0, 100)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SenseiColors.Obsidian.copy(alpha = (1f - exit).coerceIn(0f, 1f)))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onExitProgress(1f)
                onFinished()
            }
    ) {
        // Serene obsidian backdrop: ambient spotlight + drifting bokeh specks + delicate dial arc
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - exit).coerceIn(0f, 1f) }
        ) {
            val centerPt = Offset(size.width * 0.5f, size.height * 0.41f)

            // Soft velvet radial studio glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF23232B).copy(alpha = 0.68f * glowAlpha.value),
                        Color(0xFF101015).copy(alpha = 0.34f * glowAlpha.value),
                        Color.Transparent
                    ),
                    center = centerPt,
                    radius = size.minDimension * 0.64f
                ),
                center = centerPt,
                radius = size.minDimension * 0.72f
            )

            // Serene rising silver mist particles
            mistSpecks.forEach { speck ->
                val yNorm = (speck.startYFrac - mistTime.value * speck.driftSpeed + 1f) % 1f
                val px = size.width * speck.xFrac + sin((mistTime.value * 6f + speck.startYFrac * 10f).toDouble()).toFloat() * 8.dp.toPx()
                val py = size.height * yNorm
                val edgeFade = when {
                    yNorm < 0.12f -> yNorm / 0.12f
                    yNorm > 0.88f -> (1f - yNorm) / 0.12f
                    else -> 1f
                }
                drawCircle(
                    color = Color.White.copy(alpha = speck.alpha * glowAlpha.value * edgeFade),
                    radius = speck.radiusDp.dp.toPx(),
                    center = Offset(px, py)
                )
            }

            // Calm expanding ripple halos behind the emblem
            if (halo1.value > 0f && halo1.value < 1f) {
                val p = halo1.value
                drawCircle(
                    color = Color.White.copy(alpha = (1f - p) * 0.24f),
                    radius = 64.dp.toPx() + p * 86.dp.toPx(),
                    center = centerPt,
                    style = Stroke(width = (1.3f * (1f - p * 0.5f)).dp.toPx())
                )
            }
            if (halo2.value > 0f && halo2.value < 1f) {
                val p = halo2.value
                drawCircle(
                    color = SenseiColors.Silver.copy(alpha = (1f - p) * 0.18f),
                    radius = 64.dp.toPx() + p * 108.dp.toPx(),
                    center = centerPt,
                    style = Stroke(width = (1.1f * (1f - p * 0.5f)).dp.toPx())
                )
            }

            // Precision hairline compass ring & watch-dial ticks tracing around the emblem
            val dialRadius = 86.dp.toPx()
            val arcSweep = 360f * dialArc.value
            if (arcSweep > 1f) {
                drawArc(
                    color = Color.White.copy(alpha = 0.08f * dialArc.value),
                    startAngle = -90f,
                    sweepAngle = arcSweep,
                    useCenter = false,
                    topLeft = Offset(centerPt.x - dialRadius, centerPt.y - dialRadius),
                    size = Size(dialRadius * 2f, dialRadius * 2f),
                    style = Stroke(width = 0.9.dp.toPx(), cap = StrokeCap.Round)
                )
                // Active soft brighter quadrant trail
                val outerR = dialRadius + 10.dp.toPx()
                drawArc(
                    color = Color.White.copy(alpha = 0.20f * dialArc.value),
                    startAngle = -90f,
                    sweepAngle = (90f * barProgress.value).coerceAtLeast(18f * dialArc.value),
                    useCenter = false,
                    topLeft = Offset(centerPt.x - outerR, centerPt.y - outerR),
                    size = Size(outerR * 2f, outerR * 2f),
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Subtle luxury dial tick marks (24 ticks)
            val tickAlpha = dialArc.value * 0.16f
            if (tickAlpha > 0.01f) {
                val tickInner = 94.dp.toPx()
                for (i in 0 until 24) {
                    val threshold = i / 24f
                    if (dialArc.value < threshold) continue
                    val deg = -90.0 + i * 15.0
                    val rad = Math.toRadians(deg)
                    val isMajor = i % 6 == 0
                    val tickOuter = tickInner + (if (isMajor) 7.dp.toPx() else 3.5.dp.toPx())
                    val sx = centerPt.x + (cos(rad) * tickInner).toFloat()
                    val sy = centerPt.y + (sin(rad) * tickInner).toFloat()
                    val ex = centerPt.x + (cos(rad) * tickOuter).toFloat()
                    val ey = centerPt.y + (sin(rad) * tickOuter).toFloat()
                    drawLine(
                        color = Color.White.copy(alpha = if (isMajor) tickAlpha * 1.9f else tickAlpha),
                        start = Offset(sx, sy),
                        end = Offset(ex, ey),
                        strokeWidth = (if (isMajor) 1.2f else 0.7f).dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // Subtle top-right Skip pill
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 14.dp, end = 18.dp)
                .graphicsLayer { alpha = (skipAlpha.value * contentAlpha).coerceIn(0f, 1f) }
                .clip(RoundedCornerShape(50))
                .background(Color(0x80151519))
                .border(0.75.dp, Color(0x22FFFFFF), RoundedCornerShape(50))
                .clickable {
                    onExitProgress(1f)
                    onFinished()
                }
                .padding(horizontal = 13.dp, vertical = 6.dp)
        ) {
            Text(
                text = "Skip",
                color = SenseiColors.Ash,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // Center Brand Lockup: Emblem + Title + Divider + Tagline + Capability Chips
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 52.dp)
                .graphicsLayer {
                    alpha = contentAlpha
                    translationY = -exit * 34f
                }
        ) {
            Box(
                modifier = Modifier
                    .size(118.dp)
                    .graphicsLayer {
                        alpha = logoAlpha.value
                        val s = logoScale.value * (1f - exit * 0.12f)
                        scaleX = s
                        scaleY = s
                        compositingStrategy = CompositingStrategy.Offscreen
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.sensei_emblem_transparent),
                    contentDescription = "Sensei Share Logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                // First light sheen sweep (~1.0s)
                if (sheen1.value in -0.5f..1.5f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val sx = size.width * sheen1.value
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.48f), Color.Transparent),
                                start = Offset(sx - size.width * 0.22f, 0f),
                                end = Offset(sx + size.width * 0.22f, size.height)
                            ),
                            blendMode = BlendMode.SrcAtop
                        )
                    }
                }
                // Second gentle ready gleam (~3.3s)
                if (sheen2.value in -0.5f..1.5f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val sx = size.width * sheen2.value
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.34f), Color.Transparent),
                                start = Offset(sx - size.width * 0.22f, 0f),
                                end = Offset(sx + size.width * 0.22f, size.height)
                            ),
                            blendMode = BlendMode.SrcAtop
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(54.dp))

            Text(
                text = "Sensei Share",
                color = SenseiColors.Titanium,
                fontSize = 27.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha.value
                    translationY = titleLift.value
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Expanding hairline divider with subtle center pearl dot
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.graphicsLayer { alpha = dividerProgress.value }
            ) {
                Box(
                    modifier = Modifier
                        .width((46f * dividerProgress.value).dp)
                        .height(0.8.dp)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, Color(0x55FFFFFF))
                            )
                        )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(3.5.dp)
                        .clip(CircleShape)
                        .background(SenseiColors.Silver)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .width((46f * dividerProgress.value).dp)
                        .height(0.8.dp)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color(0x55FFFFFF), Color.Transparent)
                            )
                        )
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "DIRECT  •  VERIFIED  •  OFFLINE",
                color = SenseiColors.Pewter,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 2.4.sp,
                modifier = Modifier.graphicsLayer {
                    alpha = tagAlpha.value
                    translationY = (1f - tagAlpha.value) * 8f
                }
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Three understated glass capability chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplashChip("Wi-Fi LAN", chip1.value)
                SplashChip("Hotspot", chip2.value)
                SplashChip("ZIP & QR", chip3.value)
            }
        }

        // Bottom Engine Boot Sequence: Status Text + Percentage + Slim Glowing Progress Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 42.dp)
                .padding(bottom = 52.dp)
                .graphicsLayer {
                    alpha = (footerAlpha.value * contentAlpha).coerceIn(0f, 1f)
                    translationY = exit * 16f
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(
                                if (statusIndex == 3) SenseiColors.StatusReady else SenseiColors.Silver
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    AnimatedContent(
                        targetState = statusSteps[statusIndex],
                        transitionSpec = {
                            (fadeIn(tween(260)) + slideInVertically { it / 2 }) togetherWith
                                (fadeOut(tween(200)) + slideOutVertically { -it / 2 })
                        },
                        label = "splashStatusText"
                    ) { label ->
                        Text(
                            text = label,
                            color = SenseiColors.Ash,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Text(
                    text = "$pct%",
                    color = SenseiColors.Pewter,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Slim obsidian progress rail with bright leading tip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF1A1A20))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(barProgress.value.coerceIn(0f, 1f))
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFF3F3F48),
                                    Color(0xFFD4D4D8),
                                    Color(0xFFFFFFFF)
                                )
                            )
                        )
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "SENSEI ENGINE v2.0  •  TAP TO SKIP",
                color = SenseiColors.Smoke,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.6.sp
            )
        }
    }
}

@Composable
private fun SplashChip(text: String, progress: Float) {
    Box(
        modifier = Modifier
            .graphicsLayer {
                alpha = progress.coerceIn(0f, 1f)
                translationY = (1f - progress) * 12f
            }
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF111115))
            .border(0.75.dp, Color(0x20FFFFFF), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 5.5.dp)
    ) {
        Text(
            text = text,
            color = SenseiColors.Silver,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp
        )
    }
}
