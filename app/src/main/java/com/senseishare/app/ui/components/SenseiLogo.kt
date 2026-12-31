package com.senseishare.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.senseishare.app.R

/**
 * Displays the crisp brushed-titanium Sensei Share emblem with optional soft radial aura.
 */
@Composable
fun SenseiMetallicMark(
    modifier: Modifier = Modifier,
    size: Dp = 110.dp,
    glowAlpha: Float = 0.12f,
    shimmerActive: Boolean = false
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (glowAlpha > 0f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = glowAlpha),
                            Color.White.copy(alpha = glowAlpha * 0.25f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = this.size.minDimension * 0.60f
                    )
                )
            }
        }
        Image(
            painter = painterResource(id = R.drawable.sensei_emblem_transparent),
            contentDescription = "Sensei Share Logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize(0.84f)
                .metallicShimmer(active = shimmerActive, durationMillis = 3200, highlightAlpha = 0.18f)
        )
    }
}

/**
 * Full rounded obsidian app-icon tile (used in Settings / About header).
 */
@Composable
fun SenseiAppIconTile(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    Image(
        painter = painterResource(id = R.drawable.sensei_logo_metallic),
        contentDescription = "Sensei Share App Icon",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size)
    )
}
