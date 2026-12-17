package com.cinepro.cam.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.cinepro.cam.model.CinemaLook
import com.cinepro.cam.model.CinemaPreset
import com.cinepro.cam.model.CinemaUiState
import com.cinepro.cam.model.RgbEdgeMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 100% offline 1-Tap Custom Presets Manager backed by SharedPreferences + JSON.
 * Ships with 3 studio-calibrated built-in profiles and supports unlimited custom user presets.
 */
class PresetManager(context: Context) {

    companion object {
        private const val PREFS_NAME = "cinepro_presets_prefs"
        private const val KEY_CUSTOM_PRESETS = "custom_presets_json"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAllPresets(): List<CinemaPreset> {
        return builtInPresets() + loadCustomPresets()
    }

    fun saveCurrentAsPreset(name: String, state: CinemaUiState): List<CinemaPreset> {
        val cleanName = name.trim().ifEmpty { "Custom Look" }
        val newPreset = CinemaPreset(
            id = "custom_${UUID.randomUUID()}",
            name = cleanName,
            subtitle = "${state.colorGrade.look.label} • EV ${String.format("%.1f", state.camera.evCompensation)}",
            isBuiltIn = false,
            evCompensation = state.camera.evCompensation,
            isManualExposure = state.camera.isManualExposure,
            iso = state.camera.iso,
            shutterSpeedNs = state.camera.shutterSpeedNs,
            isManualWhiteBalance = state.camera.isManualWhiteBalance,
            kelvin = state.camera.kelvin,
            tint = state.camera.tint,
            rgbEnabled = state.rgbLight.enabled,
            rgbMode = state.rgbLight.mode,
            rgbPrimaryArgb = state.rgbLight.primaryColor.toArgb(),
            rgbSecondaryArgb = state.rgbLight.secondaryColor.toArgb(),
            look = state.colorGrade.look,
            highlightsRecovery = state.colorGrade.highlightsRecovery,
            shadowsLift = state.colorGrade.shadowsLift,
            contrast = state.colorGrade.contrast,
            saturation = state.colorGrade.saturation,
            sharpness = state.colorGrade.sharpness,
            reelsSafeZoneEnabled = state.overlays.reelsSafeZoneEnabled,
            autoLockExternalMic = state.audio.autoLockExternalMic,
            micGainBoostDb = state.audio.gainBoostDb,
            noiseSuppressionEnabled = state.audio.noiseSuppressionEnabled
        )

        val updatedCustom = loadCustomPresets() + newPreset
        persistCustomPresets(updatedCustom)
        return builtInPresets() + updatedCustom
    }

    fun deleteCustomPreset(id: String): List<CinemaPreset> {
        val updatedCustom = loadCustomPresets().filterNot { it.id == id }
        persistCustomPresets(updatedCustom)
        return builtInPresets() + updatedCustom
    }

    private fun builtInPresets(): List<CinemaPreset> = listOf(
        CinemaPreset(
            id = "builtin_oppo_night_fix",
            name = "Oppo Night Fix",
            subtitle = "EV -0.7 • 50Hz • Highlights 65% • Natural Night",
            isBuiltIn = true,
            evCompensation = -0.7f,
            isManualExposure = false,
            iso = 200,
            shutterSpeedNs = 16_666_667L,
            isManualWhiteBalance = false,
            kelvin = 4500,
            tint = 0f,
            rgbEnabled = false,
            rgbMode = RgbEdgeMode.SOLID,
            rgbPrimaryArgb = Color(0xFFFFF8E1).toArgb(),
            rgbSecondaryArgb = Color(0xFFFFC107).toArgb(),
            look = CinemaLook.NATURAL_NIGHT,
            highlightsRecovery = 0.65f,
            shadowsLift = 0.12f,
            contrast = 0.06f,
            saturation = 0.04f,
            sharpness = 0.22f,
            reelsSafeZoneEnabled = false,
            autoLockExternalMic = true,
            micGainBoostDb = 0f,
            noiseSuppressionEnabled = true
        ),
        CinemaPreset(
            id = "builtin_insta_reels_rgb",
            name = "Insta Reels RGB",
            subtitle = "Dual Cyan + Gold Light • Teal & Orange • 9:16 Safe",
            isBuiltIn = true,
            evCompensation = -0.3f,
            isManualExposure = false,
            iso = 250,
            shutterSpeedNs = 16_666_667L,
            isManualWhiteBalance = false,
            kelvin = 4800,
            tint = 0f,
            rgbEnabled = true,
            rgbMode = RgbEdgeMode.DUAL_SPLIT,
            rgbPrimaryArgb = Color(0xFF00E5FF).toArgb(),
            rgbSecondaryArgb = Color(0xFFF5C451).toArgb(),
            look = CinemaLook.TEAL_ORANGE,
            highlightsRecovery = 0.35f,
            shadowsLift = 0.10f,
            contrast = 0.12f,
            saturation = 0.14f,
            sharpness = 0.25f,
            reelsSafeZoneEnabled = true,
            autoLockExternalMic = true,
            micGainBoostDb = 2.0f,
            noiseSuppressionEnabled = true
        ),
        CinemaPreset(
            id = "builtin_studio_voiceover",
            name = "Studio Voiceover",
            subtitle = "Ext Mic Lock • +6dB Gain • NS ON • Warm Studio",
            isBuiltIn = true,
            evCompensation = -0.2f,
            isManualExposure = false,
            iso = 200,
            shutterSpeedNs = 16_666_667L,
            isManualWhiteBalance = false,
            kelvin = 5000,
            tint = 0f,
            rgbEnabled = false,
            rgbMode = RgbEdgeMode.SOLID,
            rgbPrimaryArgb = Color(0xFFF5C451).toArgb(),
            rgbSecondaryArgb = Color(0xFFFF9100).toArgb(),
            look = CinemaLook.WARM_STUDIO,
            highlightsRecovery = 0.30f,
            shadowsLift = 0.08f,
            contrast = 0.08f,
            saturation = 0.06f,
            sharpness = 0.20f,
            reelsSafeZoneEnabled = false,
            autoLockExternalMic = true,
            micGainBoostDb = 6.0f,
            noiseSuppressionEnabled = true
        )
    )

    private fun loadCustomPresets(): List<CinemaPreset> {
        val raw = prefs.getString(KEY_CUSTOM_PRESETS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        CinemaPreset(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            subtitle = obj.optString("subtitle", "Custom Profile"),
                            isBuiltIn = false,
                            evCompensation = obj.optDouble("ev", -0.3).toFloat(),
                            isManualExposure = obj.optBoolean("manualExp", false),
                            iso = obj.optInt("iso", 200),
                            shutterSpeedNs = obj.optLong("shutterNs", 16_666_667L),
                            isManualWhiteBalance = obj.optBoolean("manualWb", false),
                            kelvin = obj.optInt("kelvin", 4600),
                            tint = obj.optDouble("tint", 0.0).toFloat(),
                            rgbEnabled = obj.optBoolean("rgbEnabled", false),
                            rgbMode = RgbEdgeMode.entries.getOrElse(obj.optInt("rgbMode", 1)) { RgbEdgeMode.DUAL_SPLIT },
                            rgbPrimaryArgb = obj.optInt("rgbPrimary", Color(0xFF00E5FF).toArgb()),
                            rgbSecondaryArgb = obj.optInt("rgbSecondary", Color(0xFFFF9100).toArgb()),
                            look = CinemaLook.entries.getOrElse(obj.optInt("look", 0)) { CinemaLook.NATURAL_NIGHT },
                            highlightsRecovery = obj.optDouble("highlights", 0.25).toFloat(),
                            shadowsLift = obj.optDouble("shadows", 0.08).toFloat(),
                            contrast = obj.optDouble("contrast", 0.05).toFloat(),
                            saturation = obj.optDouble("saturation", 0.04).toFloat(),
                            sharpness = obj.optDouble("sharpness", 0.20).toFloat(),
                            reelsSafeZoneEnabled = obj.optBoolean("reelsSafe", false),
                            autoLockExternalMic = obj.optBoolean("autoExtMic", true),
                            micGainBoostDb = obj.optDouble("micGain", 0.0).toFloat(),
                            noiseSuppressionEnabled = obj.optBoolean("nsEnabled", true)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistCustomPresets(presets: List<CinemaPreset>) {
        val arr = JSONArray()
        presets.forEach { p ->
            val obj = JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("subtitle", p.subtitle)
                put("ev", p.evCompensation.toDouble())
                put("manualExp", p.isManualExposure)
                put("iso", p.iso)
                put("shutterNs", p.shutterSpeedNs)
                put("manualWb", p.isManualWhiteBalance)
                put("kelvin", p.kelvin)
                put("tint", p.tint.toDouble())
                put("rgbEnabled", p.rgbEnabled)
                put("rgbMode", p.rgbMode.ordinal)
                put("rgbPrimary", p.rgbPrimaryArgb)
                put("rgbSecondary", p.rgbSecondaryArgb)
                put("look", p.look.ordinal)
                put("highlights", p.highlightsRecovery.toDouble())
                put("shadows", p.shadowsLift.toDouble())
                put("contrast", p.contrast.toDouble())
                put("saturation", p.saturation.toDouble())
                put("sharpness", p.sharpness.toDouble())
                put("reelsSafe", p.reelsSafeZoneEnabled)
                put("autoExtMic", p.autoLockExternalMic)
                put("micGain", p.micGainBoostDb.toDouble())
                put("nsEnabled", p.noiseSuppressionEnabled)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_CUSTOM_PRESETS, arr.toString()).apply()
    }
}
