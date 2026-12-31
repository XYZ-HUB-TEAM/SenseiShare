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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseishare.app.R
import com.senseishare.app.theme.SenseiColors
import com.senseishare.app.theme.SenseiFontFamily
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
 * Refined 5.0-second Obsidian Splash Screen for Sensei Share.
 * Compass ring, 24 dial ticks, ripple halos, ambient glow, AND the metallic emblem
 * all share ONE centered 220dp stage Box so they stay mathematically dead-center
 * on every Android screen height, density, notch, and font scale.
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
    val titleLift = remember { Animatable(16f) }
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
            launch {
                mistTime.animateTo(1f, tween(durationMillis = 5000, easing = LinearEasing))
            }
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
            launch {
                delay(3250)
                sheen2.animateTo(1.6f, tween(durationMillis = 900, easing = FastOutSlowInEasing))
            }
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

    val sheen1Active by remember { derivedStateOf { sheen1.value in -0.5f..1.5f } }
    val sheen2Active by remember { derivedStateOf { sheen2.value in -0.5f..1.5f } }
    val anySheenActive = sheen1Active || sheen2Active

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(SenseiColors.Obsidian.copy(alpha = (1f - exitProgress.value).coerceIn(0f, 1f)))
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onExitProgress(1f)
                onFinished()
            }
    ) {
        // Fullscreen ambient mist particles & soft backdrop vignette
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - exitProgress.value).coerceIn(0f, 1f) }
        ) {
            val mist = mistTime.value
            val glow = glowAlpha.value
            mistSpecks.forEach { speck ->
                val yNorm = (speck.startYFrac - mist * speck.driftSpeed + 1f) % 1f
                val px = size.width * speck.xFrac + sin((mist * 6f + speck.startYFrac * 10f).toDouble()).toFloat() * 8.dp.toPx()
                val py = size.height * yNorm
                val edgeFade = when {
                    yNorm < 0.12f -> yNorm / 0.12f
                    yNorm > 0.88f -> (1f - yNorm) / 0.12f
                    else -> 1f
                }
                drawCircle(
                    color = Color.White.copy(alpha = speck.alpha * glow * edgeFade),
                    radius = speck.radiusDp.dp.toPx(),
                    center = Offset(px, py)
                )
            }
        }

        // Subtle top-right Skip pill
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 14.dp, end = 18.dp)
                .graphicsLayer {
                    val contentAlpha = (1f - exitProgress.value * 1.2f).coerceIn(0f, 1f)
                    alpha = (skipAlpha.value * contentAlpha).coerceIn(0f, 1f)
                }
                .clip(RoundedCornerShape(50))
                .background(Color(0x80151519))
                .border(0.75.dp, Color(0x22FFFFFF), RoundedCornerShape(50))
                .clickable {
                    onExitProgress(1f)
                    onFinished()
                }
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(
                text = "Skip",
                fontFamily = SenseiFontFamily,
                color = SenseiColors.Ash,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // Center Brand Lockup
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 44.dp)
                .graphicsLayer {
                    val exit = exitProgress.value
                    alpha = (1f - exit * 1.2f).coerceIn(0f, 1f)
                    translationY = -exit * 34f
                }
        ) {
            // SHARED 236dp CENTERED STAGE: glow, ripples, dial ring, 24 ticks, and logo share exact center!
            Box(
                modifier = Modifier.size(236.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = center
                    val glow = glowAlpha.value
                    val dial = dialArc.value
                    val h1 = halo1.value
                    val h2 = halo2.value
                    val prog = barProgress.value

                    // Soft radial charcoal glow locked to logo center
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF25252F).copy(alpha = 0.72f * glow),
                                Color(0xFF101016).copy(alpha = 0.34f * glow),
                                Color.Transparent
                            ),
                            center = c,
                            radius = size.minDimension * 0.56f
                        ),
                        center = c,
                        radius = size.minDimension * 0.56f
                    )

                    // Calm expanding ripple halos locked to logo center
                    if (h1 > 0f && h1 < 1f) {
                        drawCircle(
                            color = Color.White.copy(alpha = (1f - h1) * 0.24f),
                            radius = 52.dp.toPx() + h1 * 60.dp.toPx(),
                            center = c,
                            style = Stroke(width = (1.25f * (1f - h1 * 0.45f)).dp.toPx())
                        )
                    }
                    if (h2 > 0f && h2 < 1f) {
                        drawCircle(
                            color = SenseiColors.Silver.copy(alpha = (1f - h2) * 0.18f),
                            radius = 52.dp.toPx() + h2 * 66.dp.toPx(),
                            center = c,
                            style = Stroke(width = (1.05f * (1f - h2 * 0.45f)).dp.toPx())
                        )
                    }

                    // Precision hairline compass ring locked to logo center
                    val dialRadius = 82.dp.toPx()
                    val arcSweep = 360f * dial
                    if (arcSweep > 1f) {
                        drawArc(
                            color = Color.White.copy(alpha = 0.09f * dial),
                            startAngle = -90f,
                            sweepAngle = arcSweep,
                            useCenter = false,
                            topLeft = Offset(c.x - dialRadius, c.y - dialRadius),
                            size = Size(dialRadius * 2f, dialRadius * 2f),
                            style = Stroke(width = 0.9.dp.toPx(), cap = StrokeCap.Round)
                        )
                        val outerR = dialRadius + 9.dp.toPx()
                        drawArc(
                            color = Color.White.copy(alpha = 0.22f * dial),
                            startAngle = -90f,
                            sweepAngle = (90f * prog).coerceAtLeast(18f * dial),
                            useCenter = false,
                            topLeft = Offset(c.x - outerR, c.y - outerR),
                            size = Size(outerR * 2f, outerR * 2f),
                            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // 24 watch-dial tick marks radiating from exact logo center
                    val tickAlpha = dial * 0.17f
                    if (tickAlpha > 0.01f) {
                        val tickInner = 91.dp.toPx()
                        for (i in 0 until 24) {
                            if (dial < i / 24f) continue
                            val rad = Math.toRadians(-90.0 + i * 15.0)
                            val isMajor = i % 6 == 0
                            val tickOuter = tickInner + (if (isMajor) 7.dp.toPx() else 3.5.dp.toPx())
                            drawLine(
                                color = Color.White.copy(alpha = if (isMajor) tickAlpha * 1.9f else tickAlpha),
                                start = Offset(c.x + (cos(rad) * tickInner).toFloat(), c.y + (sin(rad) * tickInner).toFloat()),
                                end = Offset(c.x + (cos(rad) * tickOuter).toFloat(), c.y + (sin(rad) * tickOuter).toFloat()),
                                strokeWidth = (if (isMajor) 1.2f else 0.7f).dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                // Brushed-titanium logo emblem locked dead-center inside the 236dp stage
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .graphicsLayer {
                            alpha = logoAlpha.value
                            val s = logoScale.value * (1f - exitProgress.value * 0.12f)
                            scaleX = s
                            scaleY = s
                            compositingStrategy = if (anySheenActive) {
                                CompositingStrategy.Offscreen
                            } else {
                                CompositingStrategy.Auto
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.sensei_emblem_transparent),
                        contentDescription = "Sensei Share Logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (sheen1Active) {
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
                    if (sheen2Active) {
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
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Sensei Share",
                fontFamily = SenseiFontFamily,
                color = SenseiColors.Titanium,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp,
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha.value
                    translationY = titleLift.value
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Canvas(
                modifier = Modifier
                    .width(104.dp)
                    .height(4.dp)
                    .graphicsLayer { alpha = dividerProgress.value }
            ) {
                val p = dividerProgress.value.coerceIn(0f, 1f)
                val cy = size.height / 2f
                val cx = size.width / 2f
                val wing = 44.dp.toPx() * p
                val gap = 7.75.dp.toPx()
                if (wing > 1f) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color(0x55FFFFFF)),
                            startX = cx - gap - wing,
                            endX = cx - gap
                        ),
                        start = Offset(cx - gap - wing, cy),
                        end = Offset(cx - gap, cy),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0x55FFFFFF), Color.Transparent),
                            startX = cx + gap,
                            endX = cx + gap + wing
                        ),
                        start = Offset(cx + gap, cy),
                        end = Offset(cx + gap + wing, cy),
                        strokeWidth = 0.8.dp.toPx()
                    )
                }
                drawCircle(
                    color = SenseiColors.Silver,
                    radius = 1.75.dp.toPx(),
                    center = Offset(cx, cy)
                )
            }

            Spacer(modifier = Modifier.height(11.dp))

            Text(
                text = "Direct  •  Verified  •  Offline",
                fontFamily = SenseiFontFamily,
                color = SenseiColors.Ash,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.6.sp,
                modifier = Modifier.graphicsLayer {
                    val t = tagAlpha.value
                    alpha = t
                    translationY = (1f - t) * 8f
                }
            )

            Spacer(modifier = Modifier.height(20.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplashChip("Wi-Fi LAN") { chip1.value }
                SplashChip("Hotspot") { chip2.value }
                SplashChip("ZIP & QR") { chip3.value }
            }
        }

        // Bottom Engine Boot Progress Rail isolated from the rest of the splash tree
        SplashFooter(
            statusLabel = statusSteps[statusIndex],
            isReady = statusIndex == 3,
            progressProvider = { barProgress.value },
            footerAlphaProvider = { footerAlpha.value },
            exitProvider = { exitProgress.value },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 38.dp)
                .padding(bottom = 50.dp)
        )
    }
}

@Composable
private fun SplashFooter(
    statusLabel: String,
    isReady: Boolean,
    progressProvider: () -> Float,
    footerAlphaProvider: () -> Float,
    exitProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val pct by remember(progressProvider) {
        derivedStateOf { (progressProvider() * 100f).toInt().coerceIn(0, 100) }
    }

    Column(
        modifier = modifier.graphicsLayer {
            val exit = exitProvider()
            val contentAlpha = (1f - exit * 1.2f).coerceIn(0f, 1f)
            alpha = (footerAlphaProvider() * contentAlpha).coerceIn(0f, 1f)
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
                        .background(if (isReady) SenseiColors.StatusReady else SenseiColors.Silver)
                )
                Spacer(modifier = Modifier.width(8.dp))
                AnimatedContent(
                    targetState = statusLabel,
                    transitionSpec = {
                        (fadeIn(tween(260)) + slideInVertically { it / 2 }) togetherWith
                            (fadeOut(tween(200)) + slideOutVertically { -it / 2 })
                    },
                    label = "splashStatusText"
                ) { label ->
                    Text(
                        text = label,
                        fontFamily = SenseiFontFamily,
                        color = SenseiColors.Ash,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Text(
                text = "$pct%",
                fontFamily = SenseiFontFamily,
                color = SenseiColors.Pewter,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF1A1A20))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        scaleX = progressProvider().coerceIn(0f, 1f)
                    }
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF3F3F48), Color(0xFFD4D4D8), Color(0xFFFFFFFF))
                        )
                    )
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Tap anywhere to skip",
            fontFamily = SenseiFontFamily,
            color = SenseiColors.Smoke,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Normal
        )
    }
}

@Composable
private fun SplashChip(text: String, progressProvider: () -> Float) {
    Box(
        modifier = Modifier
            .graphicsLayer {
                val progress = progressProvider()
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
            fontFamily = SenseiFontFamily,
            color = SenseiColors.Silver,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
