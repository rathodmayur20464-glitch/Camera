package com.cinepro.cam.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinepro.cam.R
import com.cinepro.cam.model.AudioSettingsState
import com.cinepro.cam.model.BgStudioState
import com.cinepro.cam.model.CameraFacing
import com.cinepro.cam.model.CameraManualState
import com.cinepro.cam.model.CinemaLook
import com.cinepro.cam.model.CinemaPreset
import com.cinepro.cam.model.ColorGradeState
import com.cinepro.cam.model.MicType
import com.cinepro.cam.model.RgbEdgeLightState
import com.cinepro.cam.model.RgbEdgeMode
import com.cinepro.cam.model.TeleprompterState
import com.cinepro.cam.model.VideoQualityConfig
import com.cinepro.cam.ui.theme.LocalCineProPalette
import java.util.Locale
import kotlin.math.roundToInt

private val LUXURY_RGB_SWATCHES = listOf(
    Color(0xFF2979FF), // Electric Blue
    Color(0xFFFFC107), // Warm Gold
    Color(0xFF00E676), // Emerald Green
    Color(0xFF00E5FF), // Cyber Cyan
    Color(0xFFD500F9), // Neon Purple
    Color(0xFFFF1744), // Crimson Red
    Color(0xFFFFF8E1), // Soft Studio White
    Color(0xFFFF6D00)  // Warm Sunset Orange
)

@Composable
fun GlassControlSheetContainer(
    title: String,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    headerAction: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val palette = LocalCineProPalette.current
    LuxuryGlassSurface(
        shape = RoundedCornerShape(22.dp),
        elevated = true,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = title,
                    tint = palette.primaryAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title.uppercase(Locale.US),
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                    modifier = Modifier.weight(1f)
                )
                headerAction?.invoke()
            }
            Spacer(modifier = Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
fun ManualControlPanel(
    camera: CameraManualState,
    quality: VideoQualityConfig,
    isRecording: Boolean,
    onEvChange: (Float) -> Unit,
    onToggleManualExposure: (Boolean) -> Unit,
    onIsoChange: (Int) -> Unit,
    onShutterChange: (Long) -> Unit,
    onToggleManualWb: (Boolean) -> Unit,
    onKelvinChange: (Int) -> Unit,
    onTintChange: (Float) -> Unit,
    onToggleAeAfLock: () -> Unit,
    onTorchToggle: (Boolean) -> Unit,
    onTorchLevelChange: (Int) -> Unit,
    onFpsChange: (Int) -> Unit,
    onBitrateChange: (Int) -> Unit
) {
    val palette = LocalCineProPalette.current
    GlassControlSheetContainer(
        title = "Camera2 Pro • 50Hz Anti-Flicker",
        iconRes = R.drawable.ic_exposure,
        headerAction = {
            ProPillButton(
                label = if (camera.aeAfLocked) "AE/AF LOCKED" else "AE/AF LOCK",
                iconRes = R.drawable.ic_lock,
                selected = camera.aeAfLocked,
                accentColor = palette.primaryAccent,
                onClick = onToggleAeAfLock
            )
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ProPillButton(
                label = "AUTO EV",
                iconRes = R.drawable.ic_exposure,
                selected = !camera.isManualExposure,
                onClick = { onToggleManualExposure(false) }
            )
            ProPillButton(
                label = "MANUAL ISO/S",
                iconRes = R.drawable.ic_iso,
                selected = camera.isManualExposure,
                onClick = { onToggleManualExposure(true) }
            )
        }

        if (!camera.isManualExposure) {
            ProLabeledSlider(
                label = "Exposure (EV)",
                iconRes = R.drawable.ic_exposure,
                valueText = String.format(Locale.US, "%+.1f EV", camera.evCompensation),
                value = camera.evCompensation,
                valueRange = camera.evMin..camera.evMax,
                onValueChange = onEvChange
            )
        } else {
            ProLabeledSlider(
                label = "ISO Sensitivity",
                iconRes = R.drawable.ic_iso,
                valueText = "ISO ${camera.iso}",
                value = camera.iso.toFloat(),
                valueRange = camera.isoMin.toFloat()..camera.isoMax.toFloat(),
                onValueChange = { onIsoChange(it.roundToInt()) }
            )
            val shutterDenom = (1_000_000_000.0 / camera.shutterSpeedNs.coerceAtLeast(1L)).roundToInt()
            val shutterNorm = ((camera.shutterSpeedNs - camera.shutterMinNs).toFloat() /
                (camera.shutterMaxNs - camera.shutterMinNs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
            ProLabeledSlider(
                label = "Shutter Speed",
                iconRes = R.drawable.ic_shutter,
                valueText = "1/${shutterDenom}s",
                value = shutterNorm,
                valueRange = 0f..1f,
                onValueChange = { frac ->
                    val ns = camera.shutterMinNs + ((camera.shutterMaxNs - camera.shutterMinNs) * frac).toLong()
                    onShutterChange(ns)
                }
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_kelvin),
                    contentDescription = "White Balance",
                    tint = palette.secondaryAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (camera.isManualWhiteBalance) "Manual WB (${camera.kelvin}K)" else "Auto White Balance",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            CinemaSwitch(
                checked = camera.isManualWhiteBalance,
                onCheckedChange = onToggleManualWb
            )
        }

        if (camera.isManualWhiteBalance) {
            ProLabeledSlider(
                label = "Temperature",
                iconRes = R.drawable.ic_kelvin,
                valueText = "${camera.kelvin}K",
                value = camera.kelvin.toFloat(),
                valueRange = 2800f..7500f,
                accentColor = palette.secondaryAccent,
                onValueChange = { onKelvinChange((it / 50f).roundToInt() * 50) }
            )
            ProLabeledSlider(
                label = "Green / Magenta Tint",
                iconRes = R.drawable.ic_kelvin,
                valueText = String.format(Locale.US, "%+.0f", camera.tint),
                value = camera.tint,
                valueRange = -50f..50f,
                accentColor = palette.secondaryAccent,
                onValueChange = onTintChange
            )
        }

        if (camera.facing == CameraFacing.BACK) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_torch),
                        contentDescription = "Torch",
                        tint = if (camera.torchEnabled) palette.primaryAccent else palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (camera.supportsTorchStrength) {
                            "Back Torch Strength (${camera.torchLevel}/${camera.torchMaxLevel})"
                        } else {
                            "Back Camera Torch"
                        },
                        color = palette.textPrimary,
                        fontSize = 12.sp
                    )
                }
                CinemaSwitch(checked = camera.torchEnabled, onCheckedChange = onTorchToggle)
            }
            if (camera.torchEnabled && camera.supportsTorchStrength && camera.torchMaxLevel > 1) {
                ProLabeledSlider(
                    label = "Torch Level",
                    iconRes = R.drawable.ic_torch,
                    valueText = "${camera.torchLevel}/${camera.torchMaxLevel}",
                    value = camera.torchLevel.toFloat(),
                    valueRange = 1f..camera.torchMaxLevel.toFloat(),
                    onValueChange = { onTorchLevelChange(it.roundToInt()) }
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            listOf(30, 60).forEach { fps ->
                ProPillButton(
                    label = "${fps}FPS",
                    selected = quality.fps == fps,
                    enabled = !isRecording,
                    onClick = { onFpsChange(fps) }
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            listOf(12, 20, 30).forEach { mbps ->
                ProPillButton(
                    label = "${mbps}Mbps",
                    selected = quality.bitrateMbps == mbps,
                    enabled = !isRecording,
                    accentColor = palette.secondaryAccent,
                    onClick = { onBitrateChange(mbps) }
                )
            }
        }
    }
}

@Composable
fun RgbLightControlPanel(
    state: RgbEdgeLightState,
    onToggleEnabled: (Boolean) -> Unit,
    onModeChange: (RgbEdgeMode) -> Unit,
    onPrimaryColorChange: (Color) -> Unit,
    onSecondaryColorChange: (Color) -> Unit,
    onCornerColorChange: (cornerIndex: Int, Color) -> Unit,
    onThicknessChange: (Float) -> Unit,
    onSpreadChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit
) {
    val palette = LocalCineProPalette.current
    var activeChannel by remember { mutableIntStateOf(0) }

    GlassControlSheetContainer(
        title = "Front RGB Edge & Corner Light",
        iconRes = R.drawable.ic_rgb_border,
        headerAction = {
            CinemaSwitch(checked = state.enabled, onCheckedChange = onToggleEnabled)
        }
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            RgbEdgeMode.entries.forEach { mode ->
                ProPillButton(
                    label = mode.label,
                    selected = state.mode == mode,
                    onClick = {
                        onModeChange(mode)
                        activeChannel = 0
                    }
                )
            }
        }

        if (state.mode == RgbEdgeMode.DUAL_SPLIT) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProPillButton(
                    label = "Left Glow",
                    selected = activeChannel == 0,
                    accentColor = state.primaryColor,
                    onClick = { activeChannel = 0 }
                )
                ProPillButton(
                    label = "Right Glow",
                    selected = activeChannel == 1,
                    accentColor = state.secondaryColor,
                    onClick = { activeChannel = 1 }
                )
            }
        } else if (state.mode == RgbEdgeMode.FOUR_CORNER) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                val labels = listOf("Top-L", "Top-R", "Bot-L", "Bot-R")
                val colors = listOf(state.topLeftColor, state.topRightColor, state.bottomLeftColor, state.bottomRightColor)
                labels.forEachIndexed { idx, lbl ->
                    ProPillButton(
                        label = lbl,
                        selected = activeChannel == idx,
                        accentColor = colors[idx],
                        onClick = { activeChannel = idx }
                    )
                }
            }
        }

        val currentColor = when (state.mode) {
            RgbEdgeMode.SOLID -> state.primaryColor
            RgbEdgeMode.DUAL_SPLIT -> if (activeChannel == 0) state.primaryColor else state.secondaryColor
            RgbEdgeMode.FOUR_CORNER -> when (activeChannel) {
                0 -> state.topLeftColor
                1 -> state.topRightColor
                2 -> state.bottomLeftColor
                else -> state.bottomRightColor
            }
        }

        val applyColor: (Color) -> Unit = { newColor ->
            when (state.mode) {
                RgbEdgeMode.SOLID -> onPrimaryColorChange(newColor)
                RgbEdgeMode.DUAL_SPLIT -> if (activeChannel == 0) onPrimaryColorChange(newColor) else onSecondaryColorChange(newColor)
                RgbEdgeMode.FOUR_CORNER -> onCornerColorChange(activeChannel, newColor)
            }
        }

        ColorSwatchAndHsvPicker(
            selectedColor = currentColor,
            onColorSelected = applyColor
        )

        ProLabeledSlider(
            label = "Border Thickness",
            iconRes = R.drawable.ic_rgb_border,
            valueText = "${state.borderThicknessDp.roundToInt()}dp",
            value = state.borderThicknessDp,
            valueRange = 14f..96f,
            onValueChange = onThicknessChange
        )
        ProLabeledSlider(
            label = "Corner Glow Spread",
            iconRes = R.drawable.ic_rgb_border,
            valueText = "${(state.cornerGlowSpread * 100).roundToInt()}%",
            value = state.cornerGlowSpread,
            valueRange = 0.15f..1.0f,
            accentColor = palette.secondaryAccent,
            onValueChange = onSpreadChange
        )
        ProLabeledSlider(
            label = "Softness / Brightness",
            iconRes = R.drawable.ic_rgb_border,
            valueText = "${(state.softnessOpacity * 100).roundToInt()}%",
            value = state.softnessOpacity,
            valueRange = 0.25f..1.0f,
            onValueChange = onOpacityChange
        )
    }
}

@Composable
fun BgStudioControlPanel(
    state: BgStudioState,
    onToggleSegmentation: (Boolean) -> Unit,
    onSelectSpot: (Int) -> Unit,
    onToggleSpotEnabled: (Int, Boolean) -> Unit,
    onSpotColorChange: (Int, Color) -> Unit,
    onSpotRadiusChange: (Int, Float) -> Unit,
    onSpotIntensityChange: (Int, Float) -> Unit,
    onRimIntensityChange: (Float) -> Unit
) {
    val palette = LocalCineProPalette.current
    val activeSpot = if (state.selectedSpotIndex == 0) state.spot1 else state.spot2

    GlassControlSheetContainer(
        title = "AI Virtual Background Studio",
        iconRes = R.drawable.ic_spotlight,
        headerAction = {
            CinemaSwitch(checked = state.segmentationEnabled, onCheckedChange = onToggleSegmentation)
        }
    ) {
        if (!state.segmentationEnabled) {
            Text(
                text = "Enable On-Device AI Segmentation to project 1 or 2 draggable RGB studio spotlights behind you without tinting your face. Toggle OFF anytime on long shoots to stay cool.",
                color = palette.textSecondary,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
            return@GlassControlSheetContainer
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ProPillButton(
                label = "Spotlight 1",
                iconRes = R.drawable.ic_spotlight,
                selected = state.selectedSpotIndex == 0,
                accentColor = state.spot1.color,
                onClick = { onSelectSpot(0) }
            )
            ProPillButton(
                label = "Spotlight 2",
                iconRes = R.drawable.ic_spotlight,
                selected = state.selectedSpotIndex == 1,
                accentColor = state.spot2.color,
                onClick = { onSelectSpot(1) }
            )
            Spacer(modifier = Modifier.weight(1f))
            CinemaSwitch(
                checked = activeSpot.enabled,
                onCheckedChange = { onToggleSpotEnabled(state.selectedSpotIndex, it) }
            )
        }

        ColorSwatchAndHsvPicker(
            selectedColor = activeSpot.color,
            onColorSelected = { onSpotColorChange(state.selectedSpotIndex, it) }
        )

        ProLabeledSlider(
            label = "Spotlight Radius",
            iconRes = R.drawable.ic_spotlight,
            valueText = "${(activeSpot.radius * 100).roundToInt()}%",
            value = activeSpot.radius,
            valueRange = 0.15f..0.85f,
            accentColor = activeSpot.color,
            onValueChange = { onSpotRadiusChange(state.selectedSpotIndex, it) }
        )
        ProLabeledSlider(
            label = "Light Intensity",
            iconRes = R.drawable.ic_spotlight,
            valueText = "${(activeSpot.intensity * 100).roundToInt()}%",
            value = activeSpot.intensity,
            valueRange = 0f..1.4f,
            accentColor = activeSpot.color,
            onValueChange = { onSpotIntensityChange(state.selectedSpotIndex, it) }
        )
        ProLabeledSlider(
            label = "Edge Rim-Light Glow",
            iconRes = R.drawable.ic_spotlight,
            valueText = "${(state.rimLightIntensity * 100).roundToInt()}%",
            value = state.rimLightIntensity,
            valueRange = 0f..1.0f,
            onValueChange = onRimIntensityChange
        )
    }
}

@Composable
fun ColorLookControlPanel(
    state: ColorGradeState,
    onLookChange: (CinemaLook) -> Unit,
    onHighlightsChange: (Float) -> Unit,
    onShadowsChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSaturationChange: (Float) -> Unit,
    onSharpnessChange: (Float) -> Unit,
    onResetGrading: () -> Unit
) {
    val palette = LocalCineProPalette.current
    GlassControlSheetContainer(
        title = "Cinema Color & Night Grading",
        iconRes = R.drawable.ic_color_lut,
        headerAction = {
            ProPillButton(
                label = "RESET",
                selected = false,
                onClick = onResetGrading
            )
        }
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            CinemaLook.entries.forEach { look ->
                ProPillButton(
                    label = look.label,
                    iconRes = R.drawable.ic_color_lut,
                    selected = state.look == look,
                    accentColor = palette.primaryAccent,
                    onClick = { onLookChange(look) }
                )
            }
        }

        ProLabeledSlider(
            label = "Highlights Recovery",
            iconRes = R.drawable.ic_exposure,
            valueText = String.format(Locale.US, "%+.0f", state.highlightsRecovery * 100),
            value = state.highlightsRecovery,
            valueRange = -1f..1f,
            onValueChange = onHighlightsChange
        )
        ProLabeledSlider(
            label = "Shadows Lift",
            iconRes = R.drawable.ic_exposure,
            valueText = String.format(Locale.US, "%+.0f", state.shadowsLift * 100),
            value = state.shadowsLift,
            valueRange = -1f..1f,
            accentColor = palette.secondaryAccent,
            onValueChange = onShadowsChange
        )
        ProLabeledSlider(
            label = "Contrast",
            iconRes = R.drawable.ic_color_lut,
            valueText = String.format(Locale.US, "%+.0f", state.contrast * 100),
            value = state.contrast,
            valueRange = -1f..1f,
            onValueChange = onContrastChange
        )
        ProLabeledSlider(
            label = "Saturation",
            iconRes = R.drawable.ic_color_lut,
            valueText = String.format(Locale.US, "%+.0f", state.saturation * 100),
            value = state.saturation,
            valueRange = -1f..1f,
            accentColor = palette.secondaryAccent,
            onValueChange = onSaturationChange
        )
        ProLabeledSlider(
            label = "Detail Sharpness",
            iconRes = R.drawable.ic_color_lut,
            valueText = "${(state.sharpness * 100).roundToInt()}%",
            value = state.sharpness,
            valueRange = 0f..1f,
            onValueChange = onSharpnessChange
        )
    }
}

@Composable
fun MicProControlPanel(
    audio: AudioSettingsState,
    onAutoLockChange: (Boolean) -> Unit,
    onSelectMic: (Int) -> Unit,
    onGainBoostChange: (Float) -> Unit,
    onNoiseSuppressionChange: (Boolean) -> Unit,
    onAgcChange: (Boolean) -> Unit,
    onRefreshMics: () -> Unit
) {
    val palette = LocalCineProPalette.current
    GlassControlSheetContainer(
        title = "External Mic Pro • 48kHz PCM",
        iconRes = R.drawable.ic_mic_settings,
        headerAction = {
            ProPillButton(
                label = "SCAN",
                selected = false,
                accentColor = palette.secondaryAccent,
                onClick = onRefreshMics
            )
        }
    ) {
        LiveVuAudioMeter(
            rmsNormalized = audio.rmsLevelNormalized,
            peakNormalized = audio.peakLevelNormalized,
            rmsDb = audio.rmsDb,
            isClipping = audio.isClipWarning,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto-Lock External Mic",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Forces USB-C / 3.5mm / BT mic over internal mic",
                    color = palette.textMuted,
                    fontSize = 10.sp
                )
            }
            CinemaSwitch(checked = audio.autoLockExternalMic, onCheckedChange = onAutoLockChange)
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            audio.detectedMics.forEach { mic ->
                val isSelected = audio.activeMic?.id == mic.id
                val iconRes = micTypeIcon(mic.type)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) palette.primaryAccent.copy(alpha = 0.16f)
                            else palette.pillInactiveFill
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) palette.primaryAccent else palette.bottomRimBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectMic(mic.id) }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = mic.displayName,
                        tint = if (isSelected) palette.primaryAccent else palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mic.displayName,
                            color = palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isSelected) "ACTIVE • LOCKED" else "Tap to lock this microphone",
                            color = if (isSelected) palette.secondaryAccent else palette.textMuted,
                            fontSize = 10.sp
                        )
                    }
                    if (isSelected) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lock),
                            contentDescription = "Locked",
                            tint = palette.primaryAccent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        ProLabeledSlider(
            label = "Mic Gain Boost",
            iconRes = R.drawable.ic_mic_settings,
            valueText = String.format(Locale.US, "+%.1f dB", audio.gainBoostDb),
            value = audio.gainBoostDb,
            valueRange = 0f..18f,
            onValueChange = onGainBoostChange
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Voice Noise Suppression",
                color = palette.textPrimary,
                fontSize = 12.sp
            )
            CinemaSwitch(
                checked = audio.noiseSuppressionEnabled,
                onCheckedChange = onNoiseSuppressionChange
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Auto Gain Control (AGC)",
                color = palette.textPrimary,
                fontSize = 12.sp
            )
            CinemaSwitch(
                checked = audio.autoGainControlEnabled,
                onCheckedChange = onAgcChange
            )
        }
    }
}

@Composable
fun TeleprompterControlPanel(
    state: TeleprompterState,
    onToggleEnabled: (Boolean) -> Unit,
    onScriptChange: (String) -> Unit,
    onTogglePlay: () -> Unit,
    onResetScroll: () -> Unit,
    onAutoStartChange: (Boolean) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onMirrorChange: (Boolean) -> Unit
) {
    val palette = LocalCineProPalette.current
    GlassControlSheetContainer(
        title = "Glass Teleprompter (UI-Only)",
        iconRes = R.drawable.ic_teleprompter,
        headerAction = {
            CinemaSwitch(checked = state.enabled, onCheckedChange = onToggleEnabled)
        }
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ProPillButton(
                label = if (state.isPlaying) "PAUSE SCROLL" else "PLAY SCROLL",
                iconRes = R.drawable.ic_teleprompter,
                selected = state.isPlaying,
                accentColor = palette.secondaryAccent,
                onClick = onTogglePlay
            )
            ProPillButton(
                label = "RESET TOP",
                selected = false,
                onClick = onResetScroll
            )
        }

        OutlinedTextField(
            value = state.script,
            onValueChange = onScriptChange,
            label = {
                Text(
                    text = "Paste Hindi / Marathi / English Script",
                    color = palette.textSecondary,
                    fontSize = 11.sp
                )
            },
            textStyle = TextStyle(
                color = palette.textPrimary,
                fontSize = 13.sp,
                lineHeight = 18.sp
            ),
            minLines = 3,
            maxLines = 5,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.primaryAccent,
                unfocusedBorderColor = palette.bottomRimBorder,
                cursorColor = palette.primaryAccent
            ),
            modifier = Modifier.fillMaxWidth()
        )

        ProLabeledSlider(
            label = "Scroll Speed",
            iconRes = R.drawable.ic_teleprompter,
            valueText = "${(state.scrollSpeed * 100).roundToInt()}%",
            value = state.scrollSpeed,
            valueRange = 0.1f..1.0f,
            accentColor = palette.secondaryAccent,
            onValueChange = onSpeedChange
        )
        ProLabeledSlider(
            label = "Font Size",
            iconRes = R.drawable.ic_teleprompter,
            valueText = "${state.fontSizeSp.roundToInt()}sp",
            value = state.fontSizeSp,
            valueRange = 13f..30f,
            onValueChange = onFontSizeChange
        )
        ProLabeledSlider(
            label = "Glass Opacity",
            iconRes = R.drawable.ic_teleprompter,
            valueText = "${(state.boxOpacity * 100).roundToInt()}%",
            value = state.boxOpacity,
            valueRange = 0.25f..1.0f,
            onValueChange = onOpacityChange
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Auto-Scroll on Record", color = palette.textPrimary, fontSize = 12.sp)
            CinemaSwitch(checked = state.autoStartOnRecord, onCheckedChange = onAutoStartChange)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Mirror Text (Rig Glass)", color = palette.textPrimary, fontSize = 12.sp)
            CinemaSwitch(checked = state.mirrorText, onCheckedChange = onMirrorChange)
        }
    }
}

@Composable
fun PresetsControlPanel(
    presets: List<CinemaPreset>,
    activePresetId: String?,
    onApplyPreset: (CinemaPreset) -> Unit,
    onSavePreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit
) {
    val palette = LocalCineProPalette.current
    var newPresetName by remember { mutableStateOf("") }

    GlassControlSheetContainer(
        title = "1-Tap Cinema Presets",
        iconRes = R.drawable.ic_presets
    ) {
        // Save current setup as a custom preset
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = newPresetName,
                onValueChange = { newPresetName = it },
                placeholder = {
                    Text(
                        text = "New preset name...",
                        color = palette.textMuted,
                        fontSize = 11.sp
                    )
                },
                singleLine = true,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 12.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primaryAccent,
                    unfocusedBorderColor = palette.bottomRimBorder,
                    cursorColor = palette.primaryAccent
                ),
                modifier = Modifier.weight(1f)
            )
            ProPillButton(
                label = "SAVE",
                iconRes = R.drawable.ic_presets,
                selected = true,
                accentColor = palette.primaryAccent,
                onClick = {
                    if (newPresetName.isNotBlank()) {
                        onSavePreset(newPresetName.trim())
                        newPresetName = ""
                    } else {
                        onSavePreset("Studio Look ${presets.size + 1}")
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        presets.forEach { preset ->
            val isActive = preset.id == activePresetId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isActive) palette.primaryAccent.copy(alpha = 0.18f)
                        else palette.pillInactiveFill
                    )
                    .border(
                        width = 1.dp,
                        color = if (isActive) palette.primaryAccent else palette.bottomRimBorder,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onApplyPreset(preset) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_presets),
                    contentDescription = preset.name,
                    tint = if (isActive) palette.primaryAccent else palette.secondaryAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preset.name,
                        color = palette.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = preset.subtitle,
                        color = palette.textSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!preset.isBuiltIn) {
                    Spacer(modifier = Modifier.width(6.dp))
                    ProPillButton(
                        label = "DEL",
                        selected = false,
                        accentColor = palette.dangerAccent,
                        onClick = { onDeletePreset(preset.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchAndHsvPicker(
    selectedColor: Color,
    onColorSelected: (Color) -> Unit
) {
    val palette = LocalCineProPalette.current
    val triggerHaptic = rememberCinemaSliderHaptic()
    val hsvArray = remember(selectedColor) {
        val arr = FloatArray(3)
        android.graphics.Color.RGBToHSV(
            (selectedColor.red * 255f).roundToInt(),
            (selectedColor.green * 255f).roundToInt(),
            (selectedColor.blue * 255f).roundToInt(),
            arr
        )
        arr
    }
    var hue by remember(selectedColor) { mutableFloatStateOf(hsvArray[0]) }
    var sat by remember(selectedColor) { mutableFloatStateOf(hsvArray[1]) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            LUXURY_RGB_SWATCHES.forEach { swatch ->
                val isCurrent = swatch == selectedColor
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(
                            width = if (isCurrent) 2.5.dp else 1.dp,
                            color = if (isCurrent) palette.textPrimary else palette.bottomRimBorder,
                            shape = CircleShape
                        )
                        .clickable { onColorSelected(swatch) }
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Red,
                            Color.Yellow,
                            Color.Green,
                            Color.Cyan,
                            Color.Blue,
                            Color.Magenta,
                            Color.Red
                        )
                    )
                )
        )
        Slider(
            value = hue,
            onValueChange = { newHue ->
                hue = newHue
                triggerHaptic((newHue / 12f).roundToInt())
                onColorSelected(Color.hsv(newHue, sat.coerceAtLeast(0.15f), 1f))
            },
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(
                thumbColor = Color.hsv(hue, sat, 1f),
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent
            ),
            modifier = Modifier.height(24.dp)
        )
        ProLabeledSlider(
            label = "Color Saturation",
            valueText = "${(sat * 100).roundToInt()}%",
            value = sat,
            valueRange = 0f..1f,
            accentColor = Color.hsv(hue, sat, 1f),
            onValueChange = { newSat ->
                sat = newSat
                onColorSelected(Color.hsv(hue, newSat, 1f))
            }
        )
    }
}

@Composable
fun ProLabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    @DrawableRes iconRes: Int? = null,
    accentColor: Color = LocalCineProPalette.current.primaryAccent
) {
    val palette = LocalCineProPalette.current
    val triggerHaptic = rememberCinemaSliderHaptic()
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (iconRes != null) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = label,
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = label,
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = valueText,
                color = palette.textPrimary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { next ->
                val bucket = (((next - valueRange.start) / span) * 24f).roundToInt()
                triggerHaptic(bucket)
                onValueChange(next)
            },
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = palette.sliderTrackInactive
            ),
            modifier = Modifier.height(28.dp)
        )
    }
}

@Composable
fun ProPillButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    @DrawableRes iconRes: Int? = null,
    accentColor: Color = LocalCineProPalette.current.primaryAccent,
    enabled: Boolean = true
) {
    val palette = LocalCineProPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) accentColor.copy(alpha = 0.22f)
                else palette.pillInactiveFill
            )
            .border(
                width = 0.9.dp,
                color = if (selected) accentColor else palette.bottomRimBorder,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = if (selected) accentColor else palette.textSecondary,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = label,
            color = if (!enabled) palette.textMuted else if (selected) palette.textPrimary else palette.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun CinemaSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalCineProPalette.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = palette.switchCheckedThumb,
            checkedTrackColor = palette.primaryAccent,
            uncheckedThumbColor = palette.textSecondary,
            uncheckedTrackColor = palette.pillInactiveFill,
            uncheckedBorderColor = palette.bottomRimBorder
        )
    )
}

@DrawableRes
fun micTypeIcon(type: MicType?): Int {
    return when (type) {
        MicType.USB -> R.drawable.ic_mic_usb
        MicType.BLUETOOTH -> R.drawable.ic_mic_bluetooth
        MicType.WIRED -> R.drawable.ic_mic_wired
        MicType.INTERNAL, null -> R.drawable.ic_mic_internal
    }
}
