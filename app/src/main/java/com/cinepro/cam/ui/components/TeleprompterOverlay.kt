package com.cinepro.cam.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinepro.cam.R
import com.cinepro.cam.model.TeleprompterState
import com.cinepro.cam.ui.theme.LocalCineProPalette
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Floating, draggable Glass Teleprompter positioned near the top front camera lens
 * so eye contact remains natural. Supports Hindi, Marathi, and English scripts,
 * horizontal mirror mode, and smooth auto-scroll. Strictly UI-only (never recorded).
 */
@Composable
fun TeleprompterOverlay(
    state: TeleprompterState,
    onTogglePlay: () -> Unit,
    onResetScroll: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.enabled,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val palette = LocalCineProPalette.current
        val scrollState = rememberScrollState()
        val density = LocalDensity.current

        // Reset scroll position when requested
        LaunchedEffect(state.resetSignal) {
            if (state.resetSignal > 0L) {
                scrollState.scrollTo(0)
            }
        }

        // Smooth 60fps auto-scroll loop when Playing
        LaunchedEffect(state.isPlaying, state.scrollSpeed) {
            if (!state.isPlaying) return@LaunchedEffect
            var fractionalAccumulator = 0f
            while (state.isPlaying) {
                delay(16L)
                val pxPerTick = 0.35f + state.scrollSpeed * 2.65f
                fractionalAccumulator += pxPerTick
                val wholePx = fractionalAccumulator.toInt()
                if (wholePx >= 1) {
                    fractionalAccumulator -= wholePx
                    val next = (scrollState.value + wholePx).coerceAtMost(scrollState.maxValue)
                    scrollState.scrollTo(next)
                    if (next >= scrollState.maxValue && scrollState.maxValue > 0) {
                        break
                    }
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val maxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val maxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val boxW = (maxW * 0.86f).coerceAtMost(with(density) { 360.dp.toPx() })
            val boxH = with(density) { 168.dp.toPx() }
            val defaultY = with(density) { 104.dp.toPx() }

            var posX by remember { mutableFloatStateOf((maxW - boxW) / 2f) }
            var posY by remember { mutableFloatStateOf(defaultY) }

            LuxuryGlassSurface(
                shape = RoundedCornerShape(18.dp),
                alphaOverride = state.boxOpacity,
                accentBorderColor = if (state.isPlaying) palette.secondaryAccent else null,
                modifier = Modifier
                    .offset { IntOffset(posX.roundToInt(), posY.roundToInt()) }
                    .width(with(density) { boxW.toDp() })
                    .height(168.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            posX = (posX + dragAmount.x).coerceIn(8f, (maxW - boxW - 8f).coerceAtLeast(8f))
                            posY = (posY + dragAmount.y).coerceIn(24f, (maxH - boxH - 24f).coerceAtLeast(24f))
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    // Compact drag header with inline Play/Pause, Reset, and Hide controls
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_teleprompter),
                                contentDescription = "Teleprompter",
                                tint = palette.primaryAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (state.isPlaying) "SCROLLING" else "SCRIPT • DRAG",
                                color = if (state.isPlaying) palette.secondaryAccent else palette.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PrompterMiniChip(
                                label = if (state.isPlaying) "PAUSE" else "PLAY",
                                highlighted = state.isPlaying,
                                onClick = onTogglePlay
                            )
                            PrompterMiniChip(
                                label = "TOP",
                                highlighted = false,
                                onClick = onResetScroll
                            )
                            PrompterMiniChip(
                                label = "HIDE",
                                highlighted = false,
                                onClick = onClose
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Subtle eye-line reading guide strip
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(palette.primaryAccent.copy(alpha = 0.45f))
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Scrolling Script Body (supports Hindi / Marathi Devanagari & English + optional Mirror)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                    ) {
                        Text(
                            text = state.script.ifBlank { "Tap the Script tab below to paste or type your Hindi, Marathi, or English script..." },
                            color = palette.textPrimary,
                            fontSize = state.fontSizeSp.sp,
                            lineHeight = (state.fontSizeSp * 1.42f).sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .graphicsLayer {
                                    scaleX = if (state.mirrorText) -1f else 1f
                                }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrompterMiniChip(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalCineProPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (highlighted) palette.secondaryAccent.copy(alpha = 0.24f)
                else palette.pillInactiveFill
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = if (highlighted) palette.secondaryAccent else palette.textPrimary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
