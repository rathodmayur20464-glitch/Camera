package com.cinepro.cam.model

import android.net.Uri
import androidx.compose.ui.graphics.Color

enum class AppGlassTheme(val label: String) {
    OBSIDIAN_BLACK("Obsidian"),
    PEARL_WHITE("Pearl")
}

enum class MicType(val priority: Int, val prefix: String) {
    USB(priority = 100, prefix = "USB-C"),
    WIRED(priority = 90, prefix = "3.5mm"),
    BLUETOOTH(priority = 80, prefix = "BT"),
    INTERNAL(priority = 10, prefix = "Internal")
}

data class MicDeviceItem(
    val id: Int,
    val rawProductName: String,
    val displayName: String,
    val type: MicType,
    val isExternal: Boolean
)

data class AudioSettingsState(
    val detectedMics: List<MicDeviceItem> = emptyList(),
    val activeMic: MicDeviceItem? = null,
    val autoLockExternalMic: Boolean = true,
    val lockedMicId: Int? = null,
    val gainBoostDb: Float = 0f,           // 0 dB to +18 dB
    val noiseSuppressionEnabled: Boolean = true,
    val autoGainControlEnabled: Boolean = false,
    val rmsLevelNormalized: Float = 0f,    // 0.0 to 1.0 for VU meter
    val peakLevelNormalized: Float = 0f,
    val rmsDb: Float = -60f,
    val isClipWarning: Boolean = false
)

enum class CameraFacing {
    FRONT,
    BACK
}

data class CameraManualState(
    val facing: CameraFacing = CameraFacing.FRONT,
    val evCompensation: Float = -0.3f,     // Default slight -0.3 EV to prevent Oppo night overexposure
    val evMin: Float = -2.0f,
    val evMax: Float = 2.0f,
    val isManualExposure: Boolean = false,
    val iso: Int = 200,
    val isoMin: Int = 50,
    val isoMax: Int = 3200,
    val shutterSpeedNs: Long = 16_666_667L, // 1/60s default
    val shutterMinNs: Long = 1_000_000L,    // 1/1000s
    val shutterMaxNs: Long = 100_000_000L,  // 1/10s
    val isManualWhiteBalance: Boolean = false,
    val kelvin: Int = 4600,                // 2800K - 7500K
    val tint: Float = 0f,                  // -50 to +50 (green/magenta)
    val aeAfLocked: Boolean = false,
    val torchEnabled: Boolean = false,
    val torchLevel: Int = 1,
    val torchMaxLevel: Int = 1,
    val supportsTorchStrength: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 4.0f
)

enum class RgbEdgeMode(val label: String) {
    SOLID("Solid"),
    DUAL_SPLIT("Dual Split"),
    FOUR_CORNER("4-Corner")
}

data class RgbEdgeLightState(
    val enabled: Boolean = false,
    val mode: RgbEdgeMode = RgbEdgeMode.DUAL_SPLIT,
    val primaryColor: Color = Color(0xFF00E5FF),
    val secondaryColor: Color = Color(0xFFFF9100),
    val topLeftColor: Color = Color(0xFF00E5FF),
    val topRightColor: Color = Color(0xFFFF9100),
    val bottomLeftColor: Color = Color(0xFF9C27B0),
    val bottomRightColor: Color = Color(0xFFF5C451),
    val borderThicknessDp: Float = 38f,    // 14dp - 96dp
    val cornerGlowSpread: Float = 0.55f,   // 0.15 - 1.0
    val softnessOpacity: Float = 0.88f     // 0.25 - 1.0
)

data class VirtualSpotlight(
    val id: Int,
    val enabled: Boolean,
    val x: Float,                          // Normalized 0..1
    val y: Float,                          // Normalized 0..1
    val color: Color,
    val radius: Float,                     // 0.15 - 0.85
    val intensity: Float                   // 0.0 - 1.5
)

data class BgStudioState(
    val segmentationEnabled: Boolean = false,
    val selectedSpotIndex: Int = 0,
    val rimLightIntensity: Float = 0.35f,
    val spot1: VirtualSpotlight = VirtualSpotlight(
        id = 1,
        enabled = true,
        x = 0.25f,
        y = 0.30f,
        color = Color(0xFF00E5FF),
        radius = 0.45f,
        intensity = 0.85f
    ),
    val spot2: VirtualSpotlight = VirtualSpotlight(
        id = 2,
        enabled = true,
        x = 0.78f,
        y = 0.35f,
        color = Color(0xFFFF6D00),
        radius = 0.42f,
        intensity = 0.80f
    )
)

enum class CinemaLook(val presetIndex: Int, val label: String) {
    NATURAL_NIGHT(0, "Natural Night"),
    TEAL_ORANGE(1, "Teal & Orange"),
    WARM_STUDIO(2, "Warm Studio"),
    MOODY_NOIR(3, "Moody Noir")
}

data class ColorGradeState(
    val look: CinemaLook = CinemaLook.NATURAL_NIGHT,
    val highlightsRecovery: Float = 0.25f, // -1.0 to 1.0 (default +0.25 tames night indoor LEDs)
    val shadowsLift: Float = 0.08f,        // -1.0 to 1.0
    val contrast: Float = 0.05f,           // -1.0 to 1.0
    val saturation: Float = 0.04f,         // -1.0 to 1.0
    val sharpness: Float = 0.20f           // 0.0 to 1.0
)

data class VideoQualityConfig(
    val width: Int = 1080,
    val height: Int = 1920,
    val fps: Int = 30,                     // 30 or 60
    val bitrateMbps: Int = 20              // 12, 20, or 30
)

data class OverlaySettingsState(
    val zebraStripesEnabled: Boolean = false,
    val reelsSafeZoneEnabled: Boolean = false,
    val ruleOfThirdsEnabled: Boolean = true,
    val histogramEnabled: Boolean = true
)

data class TeleprompterState(
    val enabled: Boolean = false,
    val script: String = "नमस्ते दोस्तों! आज हम CinePro Cam के साथ सिनेमा क्वालिटी वीडियो शूट कर रहे हैं।\n\nWelcome to CinePro Cam! Keep your eyes right near the top lens for natural studio eye contact.",
    val isPlaying: Boolean = false,
    val autoStartOnRecord: Boolean = true,
    val scrollSpeed: Float = 0.38f,        // 0.1 to 1.0
    val fontSizeSp: Float = 18f,           // 13 to 30 sp
    val boxOpacity: Float = 0.78f,         // 0.25 to 1.0
    val mirrorText: Boolean = false,
    val resetSignal: Long = 0L
)

data class CinemaPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val isBuiltIn: Boolean,
    val evCompensation: Float,
    val isManualExposure: Boolean,
    val iso: Int,
    val shutterSpeedNs: Long,
    val isManualWhiteBalance: Boolean,
    val kelvin: Int,
    val tint: Float,
    val rgbEnabled: Boolean,
    val rgbMode: RgbEdgeMode,
    val rgbPrimaryArgb: Int,
    val rgbSecondaryArgb: Int,
    val look: CinemaLook,
    val highlightsRecovery: Float,
    val shadowsLift: Float,
    val contrast: Float,
    val saturation: Float,
    val sharpness: Float,
    val reelsSafeZoneEnabled: Boolean,
    val autoLockExternalMic: Boolean,
    val micGainBoostDb: Float,
    val noiseSuppressionEnabled: Boolean
)

data class FocusIndicatorState(
    val visible: Boolean = false,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val triggerId: Long = 0L
)

enum class ProDockTab(val label: String) {
    MANUAL("Manual"),
    RGB_LIGHT("RGB Light"),
    BG_STUDIO("BG Studio"),
    COLOR_LOOK("Color"),
    MIC_PRO("Mic Pro"),
    PROMPTER("Script"),
    PRESETS("Presets")
}

data class CinemaUiState(
    val glassTheme: AppGlassTheme = AppGlassTheme.OBSIDIAN_BLACK,
    val isCleanPreviewMode: Boolean = false,
    val isRecording: Boolean = false,
    val recordingElapsedSec: Long = 0L,
    val countdownOptionSec: Int = 0,       // 0 (Off), 3, 5, 10
    val activeCountdownSec: Int? = null,
    val freeStorageGb: Float = 0f,
    val activeTab: ProDockTab? = null,
    val audio: AudioSettingsState = AudioSettingsState(),
    val camera: CameraManualState = CameraManualState(),
    val rgbLight: RgbEdgeLightState = RgbEdgeLightState(),
    val bgStudio: BgStudioState = BgStudioState(),
    val colorGrade: ColorGradeState = ColorGradeState(),
    val videoQuality: VideoQualityConfig = VideoQualityConfig(),
    val overlays: OverlaySettingsState = OverlaySettingsState(),
    val teleprompter: TeleprompterState = TeleprompterState(),
    val presets: List<CinemaPreset> = emptyList(),
    val activePresetId: String? = null,
    val histogramBins: List<Float> = List(24) { 0f },
    val focusIndicator: FocusIndicatorState = FocusIndicatorState(),
    val lastRecordedUri: Uri? = null,
    val statusBanner: String? = null
)
