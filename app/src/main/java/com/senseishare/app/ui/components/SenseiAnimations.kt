package com.senseishare.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay

/**
 * Lightweight spring press reading animation state strictly in the graphics layer
 * (zero recomposition on press/release frames).
 */
fun Modifier.senseiBounceClick(
    scaleDown: Float = 0.96f,
    haptic: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current

    val pressProgress = animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "senseiPress"
    )

    this
        .graphicsLayer {
            val p = pressProgress.value
            val s = 1f - (1f - scaleDown) * p
            scaleX = s
            scaleY = s
            alpha = 1f - 0.12f * p
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled
        ) {
            if (haptic) {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        }
}

/**
 * Zero-recomposition entrance glide using Animatable read strictly inside graphicsLayer.
 */
fun Modifier.senseiEntrance(
    delayMillis: Int = 0,
    offsetYDp: Float = 12f
): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMillis > 0) delay(delayMillis.toLong())
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 260,
                easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
            )
        )
    }

    this.graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * offsetYDp
    }
}

/**
 * Optional diagonal metallic shimmer — off by default to avoid continuous offscreen GPU layers.
 */
fun Modifier.metallicShimmer(
    active: Boolean = false,
    durationMillis: Int = 3400,
    highlightAlpha: Float = 0.14f
): Modifier = composed {
    if (!active) return@composed this

    val transition = rememberInfiniteTransition(label = "metallicShimmer")
    val shift = transition.animateFloat(
        initialValue = -0.7f,
        targetValue = 1.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerShift"
    )

    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val w = size.width
            val h = size.height
            val startX = w * shift.value
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = highlightAlpha),
                        Color.Transparent
                    ),
                    start = Offset(startX - w * 0.25f, 0f),
                    end = Offset(startX + w * 0.25f, h)
                ),
                blendMode = BlendMode.SrcAtop
            )
        }
}

/**
 * Returns State<Float> so callers read `.value` ONLY inside graphicsLayer/Canvas (skips recomposition).
 */
@Composable
fun rememberBreathingState(
    min: Float = 0.96f,
    max: Float = 1.12f,
    durationMillis: Int = 2600
): State<Float> {
    val transition = rememberInfiniteTransition(label = "breathing")
    return transition.animateFloat(
        initialValue = min,
        targetValue = max,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathingValue"
    )
}

/**
 * Returns State<Float> for zero-recomposition rotation inside graphicsLayer/Canvas.
 */
@Composable
fun rememberContinuousAngleState(durationMillis: Int = 3200): State<Float> {
    val transition = rememberInfiniteTransition(label = "orbitAngle")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "angleValue"
    )
}
