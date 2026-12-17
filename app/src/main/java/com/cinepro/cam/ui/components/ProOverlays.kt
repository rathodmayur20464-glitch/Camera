package com.cinepro.cam.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinepro.cam.model.BgStudioState
import com.cinepro.cam.model.FocusIndicatorState
import com.cinepro.cam.model.VirtualSpotlight
import com.cinepro.cam.ui.theme.CineProColors
import com.cinepro.cam.ui.theme.LocalCineProPalette
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * UI-only Rule of Thirds framing grid (never baked into recorded video).
 */
@Composable
fun RuleOfThirdsGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val stroke = 1.dp.toPx()
        val lineColor = Color.White.copy(alpha = 0.22f)
        val thirdW = size.width / 3f
        val thirdH = size.height / 3f

        drawLine(lineColor, Offset(thirdW, 0f), Offset(thirdW, size.height), stroke)
        drawLine(lineColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), stroke)
        drawLine(lineColor, Offset(0f, thirdH), Offset(size.width, thirdH), stroke)
        drawLine(lineColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), stroke)
    }
}

/**
 * UI-only Instagram Reels 9:16 Safe-Zone Guide showing top caption, right action column,
 * and bottom description clearance zones so creators keep faces & text unobstructed.
 */
@Composable
fun ReelsSafeZoneOverlay(modifier: Modifier = Modifier) {
    val palette = LocalCineProPalette.current
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val topUnsafe = h * 0.13f
        val bottomUnsafe = h * 0.22f
        val rightUnsafe = w * 0.16f

        val tint = palette.secondaryAccent.copy(alpha = 0.16f)
        drawRect(tint, Offset(0f, 0f), Size(w, topUnsafe))
        drawRect(tint, Offset(0f, h - bottomUnsafe), Size(w, bottomUnsafe))
        drawRect(tint, Offset(w - rightUnsafe, topUnsafe), Size(rightUnsafe, h - topUnsafe - bottomUnsafe))

        val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
        drawRect(
            color = palette.secondaryAccent.copy(alpha = 0.78f),
            topLeft = Offset(w * 0.04f, topUnsafe),
            size = Size(w - rightUnsafe - w * 0.04f, h - topUnsafe - bottomUnsafe),
            style = Stroke(width = 1.5.dp.toPx(), pathEffect = dash)
        )
    }
}

/**
 * Animated cinema-grade SVG-style tap-to-focus reticle with AE/AF lock accent.
 */
@Composable
fun TapToFocusReticle(
    focusState: FocusIndicatorState,
    aeAfLocked: Boolean,
    modifier: Modifier = Modifier
) {
    if (!focusState.visible) return

    val palette = LocalCineProPalette.current
    val scaleAnim = remember(focusState.triggerId) { Animatable(1.45f) }
    LaunchedEffect(focusState.triggerId) {
        scaleAnim.animateTo(
            targetValue = 1.0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        )
    }

    val reticleColor = if (aeAfLocked) palette.primaryAccent else palette.secondaryAccent

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = focusState.x * size.width
        val cy = focusState.y * size.height
        val half = 34.dp.toPx() * scaleAnim.value
        val corner = 11.dp.toPx()
        val stroke = 2.dp.toPx()

        drawLine(reticleColor, Offset(cx - half, cy - half), Offset(cx - half + corner, cy - half), stroke)
        drawLine(reticleColor, Offset(cx - half, cy - half), Offset(cx - half, cy - half + corner), stroke)

        drawLine(reticleColor, Offset(cx + half, cy - half), Offset(cx + half - corner, cy - half), stroke)
        drawLine(reticleColor, Offset(cx + half, cy - half), Offset(cx + half, cy - half + corner), stroke)

        drawLine(reticleColor, Offset(cx - half, cy + half), Offset(cx - half + corner, cy + half), stroke)
        drawLine(reticleColor, Offset(cx - half, cy + half), Offset(cx - half, cy + half - corner), stroke)

        drawLine(reticleColor, Offset(cx + half, cy + half), Offset(cx + half - corner, cy + half), stroke)
        drawLine(reticleColor, Offset(cx + half, cy + half), Offset(cx + half, cy + half - corner), stroke)

        drawCircle(reticleColor, radius = 3.dp.toPx(), center = Offset(cx, cy))
    }
}

/**
 * Draggable on-screen handles for positioning Virtual Studio Spotlights 1 & 2 behind the subject.
 */
@Composable
fun DraggableSpotlightHandles(
    bgStudio: BgStudioState,
    onSelectSpot: (Int) -> Unit,
    onDragSpot: (spotIndex: Int, newX: Float, newY: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!bgStudio.segmentationEnabled) return

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val maxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val handleSizePx = with(LocalDensity.current) { 46.dp.toPx() }

        if (bgStudio.spot1.enabled) {
            SpotlightHandleChip(
                spot = bgStudio.spot1,
                label = "S1",
                isSelected = bgStudio.selectedSpotIndex == 0,
                maxW = maxW,
                maxH = maxH,
                handleSizePx = handleSizePx,
                onSelect = { onSelectSpot(0) },
                onDrag = { x, y -> onDragSpot(0, x, y) }
            )
        }
        if (bgStudio.spot2.enabled) {
            SpotlightHandleChip(
                spot = bgStudio.spot2,
                label = "S2",
                isSelected = bgStudio.selectedSpotIndex == 1,
                maxW = maxW,
                maxH = maxH,
                handleSizePx = handleSizePx,
                onSelect = { onSelectSpot(1) },
                onDrag = { x, y -> onDragSpot(1, x, y) }
            )
        }
    }
}

@Composable
private fun SpotlightHandleChip(
    spot: VirtualSpotlight,
    label: String,
    isSelected: Boolean,
    maxW: Float,
    maxH: Float,
    handleSizePx: Float,
    onSelect: () -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val palette = LocalCineProPalette.current
    val offsetX = (spot.x * maxW - handleSizePx / 2f).roundToInt()
    val offsetY = (spot.y * maxH - handleSizePx / 2f).roundToInt()

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .offset { IntOffset(offsetX, offsetY) }
            .size(46.dp)
            .clip(CircleShape)
            .background(spot.color.copy(alpha = 0.28f))
            .border(
                width = if (isSelected) 2.5.dp else 1.5.dp,
                color = if (isSelected) palette.primaryAccent else spot.color,
                shape = CircleShape
            )
            .pointerInput(spot.id) {
                detectDragGestures(
                    onDragStart = { onSelect() }
                ) { change, dragAmount ->
                    change.consume()
                    val nx = ((spot.x * maxW + dragAmount.x) / maxW).coerceIn(0.05f, 0.95f)
                    val ny = ((spot.y * maxH + dragAmount.y) / maxH).coerceIn(0.08f, 0.88f)
                    onDrag(nx, ny)
                }
            }
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Live Green / Yellow / Red broadcast VU Audio Level Meter with instant Red Pulse Clip Alert (> -1 dBFS).
 */
@Composable
fun LiveVuAudioMeter(
    rmsNormalized: Float,
    peakNormalized: Float,
    rmsDb: Float,
    isClipping: Boolean,
    modifier: Modifier = Modifier,
    showDbReadout: Boolean = true
) {
    val palette = LocalCineProPalette.current
    val isHotClip = isClipping || rmsDb > -1.0f

    val pulseTransition = rememberInfiniteTransition(label = "AudioClipPulse")
    val clipPulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 220),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ClipPulseAlpha"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(
                    if (isHotClip) CineProColors.VuRed.copy(alpha = clipPulseAlpha * 0.45f)
                    else palette.sliderTrackInactive
                )
        ) {
            val w = size.width
            val h = size.height
            val fillW = (w * rmsNormalized.coerceIn(0f, 1f))

            if (fillW > 1f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to CineProColors.VuGreen,
                            0.65f to CineProColors.VuGreen,
                            0.82f to CineProColors.VuYellow,
                            0.94f to CineProColors.VuRed,
                            1.0f to CineProColors.VuRed
                        ),
                        startX = 0f,
                        endX = w
                    ),
                    topLeft = Offset.Zero,
                    size = Size(fillW, h),
                    cornerRadius = CornerRadius(h / 2f, h / 2f)
                )
            }

            val peakX = (w * peakNormalized.coerceIn(0f, 1f)).coerceAtMost(w - 2.dp.toPx())
            if (peakX > 2f) {
                drawRect(
                    color = if (isHotClip) CineProColors.VuRed else palette.textPrimary,
                    topLeft = Offset(peakX, 0f),
                    size = Size(2.dp.toPx(), h)
                )
            }
        }

        if (showDbReadout) {
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        if (isHotClip) CineProColors.VuRed.copy(alpha = clipPulseAlpha)
                        else Color.Transparent
                    )
                    .padding(horizontal = if (isHotClip) 4.dp else 0.dp, vertical = 1.dp)
            ) {
                Text(
                    text = if (isHotClip) "CLIP!" else "${rmsDb.roundToInt()}dB",
                    color = if (isHotClip) Color.White else palette.textSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (isHotClip) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Compact Glass Live Exposure Luma Histogram (24 bins) for the corner HUD.
 */
@Composable
fun MiniExposureHistogram(
    bins: List<Float>,
    modifier: Modifier = Modifier
) {
    val palette = LocalCineProPalette.current
    LuxuryGlassSurface(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.size(width = 114.dp, height = 44.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 7.dp, vertical = 4.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "LUMA",
                    color = palette.textMuted,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                val highlightHot = (bins.lastOrNull() ?: 0f) > 0.78f
                Text(
                    text = if (highlightHot) "HIGH" else "OK",
                    color = if (highlightHot) palette.dangerAccent else palette.secondaryAccent,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Canvas(modifier = Modifier.fillMaxSize()) {
                val count = bins.size.coerceAtLeast(1)
                val barW = size.width / count.toFloat()
                val gap = 1.dp.toPx()
                for (i in 0 until count) {
                    val v = bins[i].coerceIn(0.04f, 1f)
                    val barH = size.height * v
                    val barColor = when {
                        i >= count - 3 && v > 0.65f -> palette.dangerAccent
                        i < 4 -> palette.secondaryAccent.copy(alpha = 0.8f)
                        else -> palette.primaryAccent.copy(alpha = 0.88f)
                    }
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(i * barW + gap * 0.5f, size.height - barH),
                        size = Size((barW - gap).coerceAtLeast(1f), barH),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }
        }
    }
}

/**
 * Animated Glassmorphic Countdown Timer overlay (3s / 5s / 10s) for solo shoots.
 */
@Composable
fun CountdownGlassOverlay(
    secondsRemaining: Int?,
    modifier: Modifier = Modifier
) {
    val palette = LocalCineProPalette.current
    AnimatedVisibility(
        visible = secondsRemaining != null,
        enter = fadeIn() + scaleIn(initialScale = 0.8f),
        exit = fadeOut() + scaleOut(targetScale = 1.15f),
        modifier = modifier
    ) {
        val sec = secondsRemaining ?: return@AnimatedVisibility
        val popScale = remember(sec) { Animatable(1.38f) }
        LaunchedEffect(sec) {
            popScale.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            LuxuryGlassSurface(
                shape = CircleShape,
                elevated = true,
                accentBorderColor = palette.primaryAccent,
                borderWidth = 1.6.dp,
                modifier = Modifier
                    .size(128.dp)
                    .scale(popScale.value)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Text(
                        text = "$sec",
                        color = palette.primaryAccent,
                        fontSize = 54.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "GET READY",
                        color = palette.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp
                    )
                }
            }
        }
    }
}

/**
 * Sleek glass Quick-Zoom Pill Bar (1.0x, 1.5x, 2.0x, 3.0x) synced with pinch-to-zoom.
 */
@Composable
fun QuickZoomPillBar(
    currentZoom: Float,
    maxZoom: Float,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCineProPalette.current
    val presets = remember(maxZoom) {
        listOf(1.0f, 1.5f, 2.0f, 3.0f).filter { it <= maxZoom + 0.05f }
    }

    LuxuryGlassSurface(
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            presets.forEach { target ->
                val isSelected = abs(currentZoom - target) < 0.14f
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isSelected) palette.primaryAccent.copy(alpha = 0.24f)
                            else Color.Transparent
                        )
                        .clickable { onSelectZoom(target) }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isSelected && abs(currentZoom - target) >= 0.04f) {
                            String.format(Locale.US, "%.1fx", currentZoom)
                        } else {
                            String.format(Locale.US, "%.1fx", target)
                        },
                        color = if (isSelected) palette.primaryAccent else palette.textSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}
