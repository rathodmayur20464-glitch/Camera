package com.cinepro.cam.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.cinepro.cam.model.RgbEdgeLightState
import com.cinepro.cam.model.RgbEdgeMode

/**
 * Glamorous front-camera RGB screen-edge & 4-corner cinematic fill light overlay.
 * Casts real colored light onto the subject's face in dark rooms when screen brightness is boosted.
 */
@Composable
fun RgbEdgeLightOverlay(
    state: RgbEdgeLightState,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.enabled,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val thicknessPx = state.borderThicknessDp.dp.toPx().coerceIn(24f, minOf(w, h) * 0.42f)
            val cornerRadius = (minOf(w, h) * (0.28f + state.cornerGlowSpread * 0.58f)).coerceAtLeast(120f)
            val alpha = state.softnessOpacity.coerceIn(0.2f, 1.0f)

            val tl: Color
            val tr: Color
            val bl: Color
            val br: Color
            when (state.mode) {
                RgbEdgeMode.SOLID -> {
                    tl = state.primaryColor
                    tr = state.primaryColor
                    bl = state.primaryColor
                    br = state.primaryColor
                }
                RgbEdgeMode.DUAL_SPLIT -> {
                    tl = state.primaryColor
                    bl = state.primaryColor
                    tr = state.secondaryColor
                    br = state.secondaryColor
                }
                RgbEdgeMode.FOUR_CORNER -> {
                    tl = state.topLeftColor
                    tr = state.topRightColor
                    bl = state.bottomLeftColor
                    br = state.bottomRightColor
                }
            }

            // 1. Soft 4-corner radial studio light pools
            val corners = listOf(
                Offset(0f, 0f) to tl,
                Offset(w, 0f) to tr,
                Offset(0f, h) to bl,
                Offset(w, h) to br
            )
            for ((center, color) in corners) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to color.copy(alpha = alpha),
                            0.42f to color.copy(alpha = alpha * 0.62f),
                            0.78f to color.copy(alpha = alpha * 0.16f),
                            1.0f to Color.Transparent
                        ),
                        center = center,
                        radius = cornerRadius
                    ),
                    radius = cornerRadius,
                    center = center
                )
            }

            // 2. Feathered glowing edge bars (Left, Right, Top, Bottom)
            val leftMid = Color(
                red = (tl.red + bl.red) * 0.5f,
                green = (tl.green + bl.green) * 0.5f,
                blue = (tl.blue + bl.blue) * 0.5f,
                alpha = 1f
            )
            val rightMid = Color(
                red = (tr.red + br.red) * 0.5f,
                green = (tr.green + br.green) * 0.5f,
                blue = (tr.blue + br.blue) * 0.5f,
                alpha = 1f
            )
            val topMid = Color(
                red = (tl.red + tr.red) * 0.5f,
                green = (tl.green + tr.green) * 0.5f,
                blue = (tl.blue + tr.blue) * 0.5f,
                alpha = 1f
            )
            val bottomMid = Color(
                red = (bl.red + br.red) * 0.5f,
                green = (bl.green + br.green) * 0.5f,
                blue = (bl.blue + br.blue) * 0.5f,
                alpha = 1f
            )

            // Left edge
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(leftMid.copy(alpha = alpha), leftMid.copy(alpha = alpha * 0.35f), Color.Transparent),
                    startX = 0f,
                    endX = thicknessPx
                ),
                topLeft = Offset.Zero,
                size = Size(thicknessPx, h)
            )
            // Right edge
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, rightMid.copy(alpha = alpha * 0.35f), rightMid.copy(alpha = alpha)),
                    startX = w - thicknessPx,
                    endX = w
                ),
                topLeft = Offset(w - thicknessPx, 0f),
                size = Size(thicknessPx, h)
            )
            // Top edge
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(topMid.copy(alpha = alpha), topMid.copy(alpha = alpha * 0.35f), Color.Transparent),
                    startY = 0f,
                    endY = thicknessPx
                ),
                topLeft = Offset.Zero,
                size = Size(w, thicknessPx)
            )
            // Bottom edge
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, bottomMid.copy(alpha = alpha * 0.35f), bottomMid.copy(alpha = alpha)),
                    startY = h - thicknessPx,
                    endY = h
                ),
                topLeft = Offset(0f, h - thicknessPx),
                size = Size(w, thicknessPx)
            )
        }
    }
}
