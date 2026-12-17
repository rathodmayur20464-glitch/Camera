package com.cinepro.cam.ui

import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cinepro.cam.R
import com.cinepro.cam.model.CameraFacing
import com.cinepro.cam.model.CinemaUiState
import com.cinepro.cam.model.ProDockTab
import com.cinepro.cam.ui.components.BgStudioControlPanel
import com.cinepro.cam.ui.components.ColorLookControlPanel
import com.cinepro.cam.ui.components.CountdownGlassOverlay
import com.cinepro.cam.ui.components.DraggableSpotlightHandles
import com.cinepro.cam.ui.components.LiveVuAudioMeter
import com.cinepro.cam.ui.components.LuxuryGlassSurface
import com.cinepro.cam.ui.components.ManualControlPanel
import com.cinepro.cam.ui.components.MicProControlPanel
import com.cinepro.cam.ui.components.MiniExposureHistogram
import com.cinepro.cam.ui.components.PresetsControlPanel
import com.cinepro.cam.ui.components.QuickZoomPillBar
import com.cinepro.cam.ui.components.ReelsSafeZoneOverlay
import com.cinepro.cam.ui.components.RgbEdgeLightOverlay
import com.cinepro.cam.ui.components.RuleOfThirdsGridOverlay
import com.cinepro.cam.ui.components.TapToFocusReticle
import com.cinepro.cam.ui.components.TeleprompterControlPanel
import com.cinepro.cam.ui.components.TeleprompterOverlay
import com.cinepro.cam.ui.components.micTypeIcon
import com.cinepro.cam.ui.theme.CineProColors
import com.cinepro.cam.ui.theme.LocalCineProPalette
import java.util.Locale

@Composable
fun CameraScreen(
    uiState: CinemaUiState,
    permissionsGranted: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenLastVideo: (Uri) -> Unit,
    viewModel: CameraViewModel
) {
    if (!permissionsGranted) {
        PermissionGateScreen(onGrantClick = onRequestPermissions)
        return
    }

    val palette = LocalCineProPalette.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CineProColors.ObsidianBg)
    ) {
        // 1. Full-Bleed OpenGL ES 3.0 Camera Viewport with Tap-to-Focus + Pinch-to-Zoom
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            viewModel.onPreviewSurfaceReady(holder.surface, width.coerceAtLeast(1), height.coerceAtLeast(1))
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            viewModel.onPreviewSurfaceChanged(width, height)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            viewModel.onPreviewSurfaceDestroyed()
                        }
                    })
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) {
                            viewModel.applyPinchZoomFactor(zoom)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val nx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val ny = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                        viewModel.onTapToFocus(nx, ny)
                    }
                }
        )

        // 2. Front Camera Screen-Edge & 4-Corner RGB Cinematic Fill Light
        RgbEdgeLightOverlay(
            state = uiState.rgbLight,
            modifier = Modifier.fillMaxSize()
        )

        // 3. UI-Only Cinema Framing Guides (never baked into recorded video)
        if (!uiState.isCleanPreviewMode) {
            if (uiState.overlays.ruleOfThirdsEnabled) {
                RuleOfThirdsGridOverlay(modifier = Modifier.fillMaxSize())
            }
            if (uiState.overlays.reelsSafeZoneEnabled) {
                ReelsSafeZoneOverlay(modifier = Modifier.fillMaxSize())
            }
        }

        // 4. Draggable Virtual Studio Spotlight Handles (when AI BG Studio is active)
        if (!uiState.isCleanPreviewMode) {
            DraggableSpotlightHandles(
                bgStudio = uiState.bgStudio,
                onSelectSpot = { viewModel.selectSpotlight(it) },
                onDragSpot = { idx, x, y -> viewModel.moveSpotlight(idx, x, y) },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 5. Animated SVG-style Tap-to-Focus Reticle
        TapToFocusReticle(
            focusState = uiState.focusIndicator,
            aeAfLocked = uiState.camera.aeAfLocked,
            modifier = Modifier.fillMaxSize()
        )

        // 6. Floating Draggable Glass Teleprompter (UI-Only, never recorded)
        TeleprompterOverlay(
            state = uiState.teleprompter,
            onTogglePlay = viewModel::toggleTeleprompterPlay,
            onResetScroll = viewModel::resetTeleprompterScroll,
            onClose = { viewModel.setTeleprompterEnabled(false) },
            modifier = Modifier.fillMaxSize()
        )

        // 7. Animated Solo-Shoot Countdown Glass Overlay (3s / 5s / 10s)
        CountdownGlassOverlay(
            secondsRemaining = uiState.activeCountdownSec,
            modifier = Modifier.fillMaxSize()
        )

        // 8. Top Glassmorphic Cinema HUD (fades out cleanly in Clean Cinema Preview Mode)
        AnimatedVisibility(
            visible = !uiState.isCleanPreviewMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            TopCinemaHud(
                uiState = uiState,
                onMicPillClick = { viewModel.toggleTab(ProDockTab.MIC_PRO) },
                onToggleTheme = viewModel::toggleGlassTheme,
                onCycleTimer = viewModel::cycleCountdownTimer,
                onToggleHistogram = viewModel::toggleHistogram,
                onToggleZebra = viewModel::toggleZebraStripes,
                onToggleReelsGrid = viewModel::toggleReelsSafeZone,
                onToggleCleanPreview = viewModel::toggleCleanPreviewMode
            )
        }

        // Compact Live Exposure Mini-Histogram (Top-Left below HUD when enabled)
        AnimatedVisibility(
            visible = !uiState.isCleanPreviewMode && uiState.overlays.histogramEnabled,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 104.dp)
        ) {
            MiniExposureHistogram(bins = uiState.histogramBins)
        }

        // Clean Cinema Preview Mode floating Unhide button + subtle REC dot
        AnimatedVisibility(
            visible = uiState.isCleanPreviewMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.isRecording) {
                    LuxuryGlassSurface(
                        shape = RoundedCornerShape(12.dp),
                        accentBorderColor = palette.dangerAccent
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.dangerAccent)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = formatElapsedTime(uiState.recordingElapsedSec),
                                color = palette.dangerAccent,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                LuxuryGlassSurface(
                    shape = CircleShape,
                    accentBorderColor = palette.primaryAccent,
                    modifier = Modifier
                        .size(38.dp)
                        .clickable { viewModel.toggleCleanPreviewMode() }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_hide_ui),
                            contentDescription = "Show Cinema HUD",
                            tint = palette.primaryAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Transient Status Banner
        AnimatedVisibility(
            visible = uiState.statusBanner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 112.dp)
        ) {
            uiState.statusBanner?.let { msg ->
                LuxuryGlassSurface(
                    shape = RoundedCornerShape(14.dp),
                    elevated = true,
                    accentBorderColor = palette.primaryAccent
                ) {
                    Text(
                        text = msg,
                        color = palette.primaryAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 9. Bottom Pro Control Sheet + Quick Zoom + Luxury Cinema Dock
        AnimatedVisibility(
            visible = !uiState.isCleanPreviewMode,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(palette.dockScrimTop, palette.dockScrimBottom)
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // Sleek Glass Quick-Zoom Pill Bar (when drawer is closed)
                AnimatedVisibility(
                    visible = uiState.activeTab == null && uiState.camera.maxZoomRatio > 1.1f,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    QuickZoomPillBar(
                        currentZoom = uiState.camera.zoomRatio,
                        maxZoom = uiState.camera.maxZoomRatio,
                        onSelectZoom = viewModel::setZoomRatio
                    )
                }

                // Spring-Animated Modular Pro Control Sheet
                AnimatedVisibility(
                    visible = uiState.activeTab != null,
                    enter = slideInVertically(
                        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
                        initialOffsetY = { it / 2 }
                    ) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
                ) {
                    when (uiState.activeTab) {
                        ProDockTab.MANUAL -> ManualControlPanel(
                            camera = uiState.camera,
                            quality = uiState.videoQuality,
                            isRecording = uiState.isRecording,
                            onEvChange = viewModel::setEvCompensation,
                            onToggleManualExposure = viewModel::setManualExposure,
                            onIsoChange = viewModel::setIso,
                            onShutterChange = viewModel::setShutterSpeedNs,
                            onToggleManualWb = viewModel::setManualWhiteBalance,
                            onKelvinChange = viewModel::setKelvin,
                            onTintChange = viewModel::setTint,
                            onToggleAeAfLock = viewModel::toggleAeAfLock,
                            onTorchToggle = viewModel::setTorchEnabled,
                            onTorchLevelChange = viewModel::setTorchLevel,
                            onFpsChange = viewModel::setTargetFps,
                            onBitrateChange = viewModel::setBitrateMbps
                        )
                        ProDockTab.RGB_LIGHT -> RgbLightControlPanel(
                            state = uiState.rgbLight,
                            onToggleEnabled = viewModel::setRgbLightEnabled,
                            onModeChange = viewModel::setRgbLightMode,
                            onPrimaryColorChange = viewModel::setRgbPrimaryColor,
                            onSecondaryColorChange = viewModel::setRgbSecondaryColor,
                            onCornerColorChange = viewModel::setRgbCornerColor,
                            onThicknessChange = viewModel::setRgbBorderThickness,
                            onSpreadChange = viewModel::setRgbCornerSpread,
                            onOpacityChange = viewModel::setRgbSoftnessOpacity
                        )
                        ProDockTab.BG_STUDIO -> BgStudioControlPanel(
                            state = uiState.bgStudio,
                            onToggleSegmentation = viewModel::setSegmentationEnabled,
                            onSelectSpot = viewModel::selectSpotlight,
                            onToggleSpotEnabled = viewModel::setSpotlightEnabled,
                            onSpotColorChange = viewModel::setSpotlightColor,
                            onSpotRadiusChange = viewModel::setSpotlightRadius,
                            onSpotIntensityChange = viewModel::setSpotlightIntensity,
                            onRimIntensityChange = viewModel::setRimLightIntensity
                        )
                        ProDockTab.COLOR_LOOK -> ColorLookControlPanel(
                            state = uiState.colorGrade,
                            onLookChange = viewModel::setCinemaLook,
                            onHighlightsChange = viewModel::setHighlightsRecovery,
                            onShadowsChange = viewModel::setShadowsLift,
                            onContrastChange = viewModel::setContrast,
                            onSaturationChange = viewModel::setSaturation,
                            onSharpnessChange = viewModel::setSharpness,
                            onResetGrading = viewModel::resetColorGrading
                        )
                        ProDockTab.MIC_PRO -> MicProControlPanel(
                            audio = uiState.audio,
                            onAutoLockChange = viewModel::setAutoLockExternalMic,
                            onSelectMic = viewModel::lockSpecificMic,
                            onGainBoostChange = viewModel::setMicGainBoost,
                            onNoiseSuppressionChange = viewModel::setNoiseSuppression,
                            onAgcChange = viewModel::setAutoGainControl,
                            onRefreshMics = viewModel::refreshMicrophones
                        )
                        ProDockTab.PROMPTER -> TeleprompterControlPanel(
                            state = uiState.teleprompter,
                            onToggleEnabled = viewModel::setTeleprompterEnabled,
                            onScriptChange = viewModel::setTeleprompterScript,
                            onTogglePlay = viewModel::toggleTeleprompterPlay,
                            onResetScroll = viewModel::resetTeleprompterScroll,
                            onAutoStartChange = viewModel::setTeleprompterAutoStart,
                            onSpeedChange = viewModel::setTeleprompterSpeed,
                            onFontSizeChange = viewModel::setTeleprompterFontSize,
                            onOpacityChange = viewModel::setTeleprompterOpacity,
                            onMirrorChange = viewModel::setTeleprompterMirror
                        )
                        ProDockTab.PRESETS -> PresetsControlPanel(
                            presets = uiState.presets,
                            activePresetId = uiState.activePresetId,
                            onApplyPreset = viewModel::applyPreset,
                            onSavePreset = viewModel::saveCurrentAsPreset,
                            onDeletePreset = viewModel::deleteCustomPreset
                        )
                        null -> Unit
                    }
                }

                // 7-Tab Luxury Glass Pro Dock Strip
                ProDockTabStrip(
                    activeTab = uiState.activeTab,
                    rgbLightActive = uiState.rgbLight.enabled,
                    bgStudioActive = uiState.bgStudio.segmentationEnabled,
                    externalMicActive = uiState.audio.activeMic?.isExternal == true,
                    prompterActive = uiState.teleprompter.enabled,
                    presetActive = uiState.activePresetId != null,
                    onSelectTab = viewModel::toggleTab
                )

                // Primary Cinema Action Bar: Gallery Review | Record/Stop | Camera Flip & Torch
                PrimaryCaptureBar(
                    isRecording = uiState.isRecording,
                    isCountdownActive = uiState.activeCountdownSec != null,
                    cameraFacing = uiState.camera.facing,
                    torchEnabled = uiState.camera.torchEnabled,
                    lastRecordedUri = uiState.lastRecordedUri,
                    onRecordClick = viewModel::toggleRecording,
                    onFlipClick = viewModel::flipCamera,
                    onTorchQuickToggle = { viewModel.setTorchEnabled(!uiState.camera.torchEnabled) },
                    onGalleryClick = {
                        uiState.lastRecordedUri?.let(onOpenLastVideo)
                    }
                )
            }
        }
    }
}

@Composable
private fun TopCinemaHud(
    uiState: CinemaUiState,
    onMicPillClick: () -> Unit,
    onToggleTheme: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleReelsGrid: () -> Unit,
    onToggleCleanPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCineProPalette.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: External Mic Pill + REC Timer / Video Spec Badge + Free Storage
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            val activeMic = uiState.audio.activeMic
            val isExt = activeMic?.isExternal == true
            LuxuryGlassSurface(
                shape = RoundedCornerShape(16.dp),
                accentBorderColor = if (isExt) palette.secondaryAccent else null,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clickable(onClick = onMicPillClick)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        painter = painterResource(micTypeIcon(activeMic?.type)),
                        contentDescription = "Active Microphone",
                        tint = if (isExt) palette.secondaryAccent else palette.primaryAccent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = activeMic?.displayName ?: "Internal Mic",
                        color = palette.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            LuxuryGlassSurface(
                shape = RoundedCornerShape(16.dp),
                accentBorderColor = if (uiState.isRecording) palette.dangerAccent else null
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    if (uiState.isRecording) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(palette.dangerAccent)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = formatElapsedTime(uiState.recordingElapsedSec),
                            color = palette.dangerAccent,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Text(
                            text = "1080p • ${uiState.videoQuality.fps}fps • ${uiState.videoQuality.bitrateMbps}M",
                            color = palette.primaryAccent,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = String.format(Locale.US, "%.1fGB", uiState.freeStorageGb),
                        color = palette.textSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Row 2: Live VU Audio Meter + Quick Pro Toggles (Theme, Timer, Histogram, Zebra, Reels, Clean UI)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            LuxuryGlassSurface(
                shape = RoundedCornerShape(12.dp),
                accentBorderColor = if (uiState.audio.isClipWarning) palette.dangerAccent else null,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onMicPillClick)
            ) {
                LiveVuAudioMeter(
                    rmsNormalized = uiState.audio.rmsLevelNormalized,
                    peakNormalized = uiState.audio.peakLevelNormalized,
                    rmsDb = uiState.audio.rmsDb,
                    isClipping = uiState.audio.isClipWarning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                )
            }

            HudIconToggle(
                iconRes = R.drawable.ic_theme_toggle,
                contentDescription = "Switch Obsidian / Pearl Theme",
                active = !palette.isDark,
                activeColor = palette.primaryAccent,
                onClick = onToggleTheme
            )
            HudIconToggle(
                iconRes = R.drawable.ic_timer,
                contentDescription = "Solo Countdown Timer",
                active = uiState.countdownOptionSec > 0,
                activeColor = palette.primaryAccent,
                badgeText = if (uiState.countdownOptionSec > 0) "${uiState.countdownOptionSec}s" else null,
                onClick = onCycleTimer
            )
            HudIconToggle(
                iconRes = R.drawable.ic_histogram,
                contentDescription = "Live Exposure Histogram",
                active = uiState.overlays.histogramEnabled,
                activeColor = palette.secondaryAccent,
                onClick = onToggleHistogram
            )
            HudIconToggle(
                iconRes = R.drawable.ic_zebra,
                contentDescription = "Overexposure Zebra Stripes",
                active = uiState.overlays.zebraStripesEnabled,
                activeColor = palette.dangerAccent,
                onClick = onToggleZebra
            )
            HudIconToggle(
                iconRes = R.drawable.ic_reels_grid,
                contentDescription = "Instagram Reels 9:16 Safe-Zone",
                active = uiState.overlays.reelsSafeZoneEnabled,
                activeColor = palette.secondaryAccent,
                onClick = onToggleReelsGrid
            )
            HudIconToggle(
                iconRes = R.drawable.ic_hide_ui,
                contentDescription = "Clean Cinema Preview Mode",
                active = false,
                activeColor = palette.primaryAccent,
                onClick = onToggleCleanPreview
            )
        }
    }
}

@Composable
private fun HudIconToggle(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    active: Boolean,
    activeColor: Color,
    badgeText: String? = null,
    onClick: () -> Unit
) {
    val palette = LocalCineProPalette.current
    LuxuryGlassSurface(
        shape = RoundedCornerShape(10.dp),
        accentBorderColor = if (active) activeColor else null,
        modifier = Modifier
            .size(31.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(if (active) activeColor.copy(alpha = 0.18f) else Color.Transparent)
        ) {
            if (badgeText != null) {
                Text(
                    text = badgeText,
                    color = activeColor,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold
                )
            } else {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = contentDescription,
                    tint = if (active) activeColor else palette.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun ProDockTabStrip(
    activeTab: ProDockTab?,
    rgbLightActive: Boolean,
    bgStudioActive: Boolean,
    externalMicActive: Boolean,
    prompterActive: Boolean,
    presetActive: Boolean,
    onSelectTab: (ProDockTab) -> Unit
) {
    val palette = LocalCineProPalette.current
    LuxuryGlassSurface(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            ProDockTab.entries.forEach { tab ->
                val selected = activeTab == tab
                val iconRes = when (tab) {
                    ProDockTab.MANUAL -> R.drawable.ic_exposure
                    ProDockTab.RGB_LIGHT -> R.drawable.ic_rgb_border
                    ProDockTab.BG_STUDIO -> R.drawable.ic_spotlight
                    ProDockTab.COLOR_LOOK -> R.drawable.ic_color_lut
                    ProDockTab.MIC_PRO -> R.drawable.ic_mic_settings
                    ProDockTab.PROMPTER -> R.drawable.ic_teleprompter
                    ProDockTab.PRESETS -> R.drawable.ic_presets
                }
                val featureActive = when (tab) {
                    ProDockTab.RGB_LIGHT -> rgbLightActive
                    ProDockTab.BG_STUDIO -> bgStudioActive
                    ProDockTab.MIC_PRO -> externalMicActive
                    ProDockTab.PROMPTER -> prompterActive
                    ProDockTab.PRESETS -> presetActive
                    else -> false
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(58.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) palette.primaryAccent.copy(alpha = 0.20f)
                            else Color.Transparent
                        )
                        .border(
                            width = if (selected) 1.dp else 0.dp,
                            color = if (selected) palette.primaryAccent else Color.Transparent,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 7.dp)
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = tab.label,
                        tint = when {
                            selected -> palette.primaryAccent
                            featureActive -> palette.secondaryAccent
                            else -> palette.textSecondary
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        color = if (selected) palette.textPrimary else palette.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryCaptureBar(
    isRecording: Boolean,
    isCountdownActive: Boolean,
    cameraFacing: CameraFacing,
    torchEnabled: Boolean,
    lastRecordedUri: Uri?,
    onRecordClick: () -> Unit,
    onFlipClick: () -> Unit,
    onTorchQuickToggle: () -> Unit,
    onGalleryClick: () -> Unit
) {
    val palette = LocalCineProPalette.current
    val recScale by animateFloatAsState(
        targetValue = if (isRecording || isCountdownActive) 0.92f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "RecordButtonScale"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        // Gallery / Last Clip Review
        LuxuryGlassSurface(
            shape = CircleShape,
            accentBorderColor = if (lastRecordedUri != null) palette.primaryAccent else null,
            modifier = Modifier
                .size(50.dp)
                .clickable(enabled = lastRecordedUri != null, onClick = onGalleryClick)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    painter = painterResource(R.drawable.ic_gallery),
                    contentDescription = "Review Last Video",
                    tint = if (lastRecordedUri != null) palette.primaryAccent else palette.textMuted,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Flagship Cinema Record / Stop Button
        LuxuryGlassSurface(
            shape = CircleShape,
            elevated = true,
            accentBorderColor = if (isRecording || isCountdownActive) palette.dangerAccent else palette.primaryAccent,
            borderWidth = 2.dp,
            modifier = Modifier
                .size(76.dp)
                .scale(recScale)
                .clickable(onClick = onRecordClick)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    painter = painterResource(if (isRecording || isCountdownActive) R.drawable.ic_record_stop else R.drawable.ic_record_start),
                    contentDescription = if (isRecording) "Stop Recording" else "Start Recording",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(56.dp)
                )
            }
        }

        // Camera Flip (+ Quick Torch badge on Back Camera)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (cameraFacing == CameraFacing.BACK) {
                LuxuryGlassSurface(
                    shape = CircleShape,
                    accentBorderColor = if (torchEnabled) palette.primaryAccent else null,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable(onClick = onTorchQuickToggle)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_torch),
                            contentDescription = "Toggle Back Torch",
                            tint = if (torchEnabled) palette.primaryAccent else palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            LuxuryGlassSurface(
                shape = CircleShape,
                modifier = Modifier
                    .size(50.dp)
                    .clickable(enabled = !isRecording, onClick = onFlipClick)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        painter = painterResource(R.drawable.ic_camera_flip),
                        contentDescription = "Switch Front / Back Camera",
                        tint = if (isRecording) palette.textMuted else palette.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionGateScreen(onGrantClick: () -> Unit) {
    val palette = LocalCineProPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(CineProColors.ObsidianBg)
            .padding(28.dp)
    ) {
        LuxuryGlassSurface(
            shape = RoundedCornerShape(24.dp),
            elevated = true,
            accentBorderColor = palette.primaryAccent,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = "CinePro Cam",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(84.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "CINEPRO CAM",
                    color = palette.primaryAccent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Camera, Microphone, and Bluetooth Audio access are required to lock external mics and capture 100% offline cinema video.",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onGrantClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryAccent,
                        contentColor = palette.switchCheckedThumb
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "GRANT CINEMA PERMISSIONS",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
            }
        }
    }
}

private fun formatElapsedTime(seconds: Long): String {
    val hrs = seconds / 3600
    val mins = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
