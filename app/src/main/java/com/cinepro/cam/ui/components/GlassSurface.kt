package com.cinepro.cam.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cinepro.cam.ui.theme.LocalCineProPalette

/**
 * Unified flagship cinema Glassmorphism surface supporting both Obsidian Black Glass
 * and Pearl White Frosted Glass. Applies a frosted blur backdrop layer on Android 12+ (API 31+)
 * with a crisp vertical translucent gradient fallback on API 26-30 and a 0.8dp specular rim border.
 */
@Composable
fun LuxuryGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    accentBorderColor: Color? = null,
    elevated: Boolean = false,
    alphaOverride: Float? = null,
    borderWidth: Dp = 0.8.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalCineProPalette.current
    val topColor = (if (elevated) palette.glassElevated else palette.glassGradientTop).let { base ->
        if (alphaOverride != null) base.copy(alpha = (base.alpha * alphaOverride).coerceIn(0.15f, 0.96f)) else base
    }
    val bottomColor = (if (elevated) palette.glassFill else palette.glassGradientBottom).let { base ->
        if (alphaOverride != null) base.copy(alpha = (base.alpha * alphaOverride).coerceIn(0.12f, 0.92f)) else base
    }

    val borderBrush = if (accentBorderColor != null) {
        Brush.verticalGradient(
            listOf(
                accentBorderColor.copy(alpha = 0.92f),
                accentBorderColor.copy(alpha = 0.42f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(palette.topSpecularBorder, palette.bottomRimBorder)
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .border(width = borderWidth, brush = borderBrush, shape = shape)
    ) {
        // Frosted glass sheen layer (uses real RenderEffect blur on API 31+ without blurring foreground text)
        val backdropModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
                .blur(radius = 16.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
        } else {
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
        }
        Box(modifier = backdropModifier)

        // Subtle top specular highlight band for authentic optical glass depth
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.topSpecularBorder.copy(alpha = if (palette.isDark) 0.10f else 0.24f),
                            0.25f to Color.Transparent,
                            1.0f to Color.Transparent
                        )
                    )
                )
        )

        content()
    }
}

/**
 * Throttled tactile haptic helper for cinema sliders & dials (TextHandleMove).
 */
@Composable
fun rememberCinemaSliderHaptic(): (stepBucket: Int) -> Unit {
    val haptic = LocalHapticFeedback.current
    val lastBucket = remember { intArrayOf(Int.MIN_VALUE) }
    return remember(haptic) {
        { bucket ->
            if (bucket != lastBucket[0]) {
                lastBucket[0] = bucket
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }
}
