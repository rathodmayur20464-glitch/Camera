package com.cinepro.cam.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.cinepro.cam.model.AppGlassTheme

object CineProColors {
    val ObsidianBg = Color(0xFF090A0F)
    val GlassSurface = Color(0x990B0D14)
    val GlassSurfaceElevated = Color(0xCC121521)
    val HairlineBorder = Color(0x2EFFFFFF)
    val HairlineGold = Color(0x66F5C451)
    val ChampagneGold = Color(0xFFF5C451)
    val ElectricCyan = Color(0xFF00E5FF)
    val CinemaRed = Color(0xFFFF3B4E)
    val VuGreen = Color(0xFF00E676)
    val VuYellow = Color(0xFFFFD600)
    val VuRed = Color(0xFFFF1744)
    val TextPrimary = Color(0xFFF7F8FC)
    val TextSecondary = Color(0xFFA6ACBE)
    val TextMuted = Color(0xFF6B7185)
}

data class CineProPalette(
    val isDark: Boolean,
    val glassFill: Color,
    val glassElevated: Color,
    val glassGradientTop: Color,
    val glassGradientBottom: Color,
    val topSpecularBorder: Color,
    val bottomRimBorder: Color,
    val primaryAccent: Color,
    val secondaryAccent: Color,
    val dangerAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val pillInactiveFill: Color,
    val sliderTrackInactive: Color,
    val switchCheckedThumb: Color,
    val dockScrimTop: Color,
    val dockScrimBottom: Color
)

val ObsidianGlassPalette = CineProPalette(
    isDark = true,
    glassFill = Color(0x990B0D14),
    glassElevated = Color(0xCC121521),
    glassGradientTop = Color(0xB8181C2B),
    glassGradientBottom = Color(0x99090B12),
    topSpecularBorder = Color(0x52FFFFFF),
    bottomRimBorder = Color(0x18FFFFFF),
    primaryAccent = Color(0xFFF5C451),     // Champagne Gold
    secondaryAccent = Color(0xFF00E5FF),   // Electric Cyan
    dangerAccent = Color(0xFFFF3B4E),
    textPrimary = Color(0xFFF7F8FC),
    textSecondary = Color(0xFFA6ACBE),
    textMuted = Color(0xFF6B7185),
    pillInactiveFill = Color(0x22FFFFFF),
    sliderTrackInactive = Color(0x33FFFFFF),
    switchCheckedThumb = Color(0xFF090A0F),
    dockScrimTop = Color(0x00090A0F),
    dockScrimBottom = Color(0xD6090A0F)
)

val PearlFrostedPalette = CineProPalette(
    isDark = false,
    glassFill = Color(0xB3F4F6FA),
    glassElevated = Color(0xD9FFFFFF),
    glassGradientTop = Color(0xCCFDFEFF),
    glassGradientBottom = Color(0xA6E6EBF5),
    topSpecularBorder = Color(0xE6FFFFFF),
    bottomRimBorder = Color(0x3612141C),
    primaryAccent = Color(0xFF0066FF),     // Electric Cobalt
    secondaryAccent = Color(0xFFE09100),   // Warm Amber
    dangerAccent = Color(0xFFE5253A),
    textPrimary = Color(0xFF12141C),       // Deep Charcoal
    textSecondary = Color(0xFF3E4456),
    textMuted = Color(0xFF6B7287),
    pillInactiveFill = Color(0x1612141C),
    sliderTrackInactive = Color(0x2612141C),
    switchCheckedThumb = Color(0xFFFFFFFF),
    dockScrimTop = Color(0x00F4F6FA),
    dockScrimBottom = Color(0x99DCE2EE)
)

val LocalCineProPalette = staticCompositionLocalOf { ObsidianGlassPalette }

private val CineProDarkScheme = darkColorScheme(
    primary = ObsidianGlassPalette.primaryAccent,
    onPrimary = Color(0xFF141108),
    secondary = ObsidianGlassPalette.secondaryAccent,
    onSecondary = Color(0xFF04181D),
    tertiary = ObsidianGlassPalette.dangerAccent,
    background = CineProColors.ObsidianBg,
    onBackground = ObsidianGlassPalette.textPrimary,
    surface = ObsidianGlassPalette.glassFill,
    onSurface = ObsidianGlassPalette.textPrimary,
    surfaceVariant = ObsidianGlassPalette.glassElevated,
    onSurfaceVariant = ObsidianGlassPalette.textSecondary,
    outline = ObsidianGlassPalette.topSpecularBorder
)

private val CineProPearlScheme = lightColorScheme(
    primary = PearlFrostedPalette.primaryAccent,
    onPrimary = Color.White,
    secondary = PearlFrostedPalette.secondaryAccent,
    onSecondary = Color.White,
    tertiary = PearlFrostedPalette.dangerAccent,
    background = Color(0xFFF4F6FA),
    onBackground = PearlFrostedPalette.textPrimary,
    surface = PearlFrostedPalette.glassFill,
    onSurface = PearlFrostedPalette.textPrimary,
    surfaceVariant = PearlFrostedPalette.glassElevated,
    onSurfaceVariant = PearlFrostedPalette.textSecondary,
    outline = PearlFrostedPalette.bottomRimBorder
)

private val CineProTypography = Typography(
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.4.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        letterSpacing = 0.6.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        letterSpacing = 0.5.sp
    )
)

@Composable
fun CineProTheme(
    glassTheme: AppGlassTheme = AppGlassTheme.OBSIDIAN_BLACK,
    content: @Composable () -> Unit
) {
    val palette = if (glassTheme == AppGlassTheme.OBSIDIAN_BLACK) {
        ObsidianGlassPalette
    } else {
        PearlFrostedPalette
    }
    val colorScheme = if (glassTheme == AppGlassTheme.OBSIDIAN_BLACK) {
        CineProDarkScheme
    } else {
        CineProPearlScheme
    }

    CompositionLocalProvider(LocalCineProPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CineProTypography,
            content = content
        )
    }
}
