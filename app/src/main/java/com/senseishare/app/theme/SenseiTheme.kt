package com.senseishare.app.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.senseishare.app.R

/**
 * Bundled Inter typeface for smooth, crisp, modern rendering across all Android OEMs.
 */
val SenseiFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)

/**
 * Sensei Share — Obsidian Monochrome Palette.
 * Strict Dark Black / Dark Gray surfaces with titanium-silver highlights.
 */
object SenseiColors {
    val Obsidian = Color(0xFF050506)        // True deep matte black base
    val Carbon = Color(0xFF0D0D0F)          // Secondary surface / sheets
    val Graphite = Color(0xFF151518)        // Elevated cards
    val Charcoal = Color(0xFF1D1D22)        // Pressed / nested containers
    val Slate = Color(0xFF26262C)           // Active pills / control fill
    val Hairline = Color(0xFF2C2C33)        // Crisp subtle border
    val HairlineBright = Color(0x28FFFFFF)  // Glass specular edge

    val Titanium = Color(0xFFF5F5F7)        // Primary crisp text & active icons
    val Silver = Color(0xFFD4D4D8)          // High-contrast metallic accents
    val Ash = Color(0xFFA1A1AA)             // Secondary text
    val Pewter = Color(0xFF6B6B74)          // Muted captions / labels
    val Smoke = Color(0xFF3F3F46)           // Inactive dividers / track

    // Subtle desaturated semantic status cues (tiny dots/badges only)
    val StatusReady = Color(0xFF9EE6C8)     // Muted steel-mint
    val StatusHotspot = Color(0xFFE5E7EB)   // Crisp moonlight silver
    val StatusError = Color(0xFFE5989B)     // Muted steel-rose
}

private val SenseiDarkColorScheme = darkColorScheme(
    primary = SenseiColors.Titanium,
    onPrimary = SenseiColors.Obsidian,
    primaryContainer = SenseiColors.Slate,
    onPrimaryContainer = SenseiColors.Titanium,
    secondary = SenseiColors.Silver,
    onSecondary = SenseiColors.Obsidian,
    secondaryContainer = SenseiColors.Charcoal,
    onSecondaryContainer = SenseiColors.Silver,
    tertiary = SenseiColors.Ash,
    onTertiary = SenseiColors.Obsidian,
    background = SenseiColors.Obsidian,
    onBackground = SenseiColors.Titanium,
    surface = SenseiColors.Carbon,
    onSurface = SenseiColors.Titanium,
    surfaceVariant = SenseiColors.Graphite,
    onSurfaceVariant = SenseiColors.Ash,
    outline = SenseiColors.Hairline,
    outlineVariant = Color(0xFF1E1E24),
    error = SenseiColors.StatusError,
    onError = SenseiColors.Obsidian,
)

private val SenseiTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.6).sp,
        color = SenseiColors.Titanium
    ),
    headlineMedium = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp,
        color = SenseiColors.Titanium
    ),
    titleLarge = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
        color = SenseiColors.Titanium
    ),
    titleMedium = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp,
        color = SenseiColors.Titanium
    ),
    bodyMedium = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        color = SenseiColors.Ash
    ),
    bodySmall = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.1.sp,
        color = SenseiColors.Pewter
    ),
    labelLarge = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
        color = SenseiColors.Titanium
    ),
    labelSmall = TextStyle(
        fontFamily = SenseiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp,
        color = SenseiColors.Pewter
    )
)

@Composable
fun SenseiShareTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SenseiDarkColorScheme,
        typography = SenseiTypography
    ) {
        ProvideTextStyle(
            value = TextStyle(fontFamily = SenseiFontFamily),
            content = content
        )
    }
}
