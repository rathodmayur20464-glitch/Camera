package com.cinepro.cam.ui

import android.app.Application
import android.content.ContentUris
import android.graphics.SurfaceTexture
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.view.Surface
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cinepro.cam.audio.AudioCapturePipeline
import com.cinepro.cam.audio.ExternalMicManager
import com.cinepro.cam.camera.Camera2ProController
import com.cinepro.cam.data.PresetManager
import com.cinepro.cam.gl.CinemaGlRenderer
import com.cinepro.cam.ml.SelfieSegmentationEngine
import com.cinepro.cam.model.AppGlassTheme
import com.cinepro.cam.model.CameraFacing
import com.cinepro.cam.model.CinemaLook
import com.cinepro.cam.model.CinemaPreset
import com.cinepro.cam.model.CinemaUiState
import com.cinepro.cam.model.ColorGradeState
import com.cinepro.cam.model.FocusIndicatorState
import com.cinepro.cam.model.MicType
import com.cinepro.cam.model.ProDockTab
import com.cinepro.cam.model.RgbEdgeMode
import com.cinepro.cam.recorder.CinemaVideoRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext

    private val _uiState = MutableStateFlow(CinemaUiState())
    val uiState: StateFlow<CinemaUiState> = _uiState.asStateFlow()

    private val presetManager = PresetManager(appContext)
    private val externalMicManager = ExternalMicManager(appContext)
    private val audioPipeline = AudioCapturePipeline(appContext)
    private val videoRecorder = CinemaVideoRecorder(appContext)

    private val segmentationEngine = SelfieSegmentationEngine { maskFrame ->
        glRenderer.submitSegmentationMask(maskFrame)
    }

    private val glRenderer = CinemaGlRenderer(
        context = appContext,
        onCameraSurfaceTextureReady = { surfaceTexture ->
            activeSurfaceTexture = surfaceTexture
            openActiveCamera()
        },
        onEncoderFrameRendered = {
            videoRecorder.drainVideoEncoder(endOfStream = false)
        }
    )

    private val cameraController = Camera2ProController(
        context = appContext,
        onCapabilitiesUpdated = { caps ->
            _uiState.update { state ->
                state.copy(
                    camera = state.camera.copy(
                        evMin = caps.evMin,
                        evMax = caps.evMax,
                        evCompensation = state.camera.evCompensation.coerceIn(caps.evMin, caps.evMax),
                        isoMin = caps.isoMin,
                        isoMax = caps.isoMax,
                        iso = state.camera.iso.coerceIn(caps.isoMin, caps.isoMax),
                        shutterMinNs = caps.shutterMinNs,
                        shutterMaxNs = caps.shutterMaxNs,
                        shutterSpeedNs = state.camera.shutterSpeedNs.coerceIn(caps.shutterMinNs, caps.shutterMaxNs),
                        supportsTorchStrength = caps.supportsTorchStrength,
                        torchMaxLevel = caps.maxTorchStrength,
                        torchLevel = state.camera.torchLevel.coerceIn(1, caps.maxTorchStrength),
                        maxZoomRatio = caps.maxZoomRatio,
                        zoomRatio = state.camera.zoomRatio.coerceIn(1.0f, caps.maxZoomRatio)
                    )
                )
            }
            glRenderer.updateCameraFacing(caps.isFrontFacing)
        },
        onSegmentationFrame = { image, rotationDegrees, _ ->
            segmentationEngine.processCameraImage(image, rotationDegrees)
        },
        onHistogramUpdated = { bins ->
            _uiState.update { it.copy(histogramBins = bins) }
        },
        onCameraError = { message ->
            showBanner(message)
        }
    )

    @Volatile
    private var activeSurfaceTexture: SurfaceTexture? = null
    private var hasPermissions = false

    private var timerJob: Job? = null
    private var countdownJob: Job? = null
    private var focusHideJob: Job? = null
    private var bannerHideJob: Job? = null

    init {
        _uiState.update { it.copy(presets = presetManager.loadAllPresets()) }
        observeMicFlows()
        refreshFreeStorage()
        loadLatestRecordedVideoUri()
    }

    private fun observeMicFlows() {
        viewModelScope.launch {
            externalMicManager.detectedMics.collect { list ->
                _uiState.update { it.copy(audio = it.audio.copy(detectedMics = list)) }
            }
        }
        viewModelScope.launch {
            externalMicManager.selectedMic.collect { activeMic ->
                _uiState.update { it.copy(audio = it.audio.copy(activeMic = activeMic)) }
                val deviceInfo = externalMicManager.getActiveAudioDeviceInfo()
                audioPipeline.selectPreferredDevice(deviceInfo, activeMic?.type ?: MicType.INTERNAL)
            }
        }
        viewModelScope.launch {
            externalMicManager.autoLockExternal.collect { autoLock ->
                _uiState.update { it.copy(audio = it.audio.copy(autoLockExternalMic = autoLock)) }
            }
        }
        viewModelScope.launch {
            externalMicManager.lockedMicId.collect { lockedId ->
                _uiState.update { it.copy(audio = it.audio.copy(lockedMicId = lockedId)) }
            }
        }
        viewModelScope.launch {
            audioPipeline.meterReading.collect { reading ->
                _uiState.update {
                    it.copy(
                        audio = it.audio.copy(
                            rmsLevelNormalized = reading.rmsNormalized,
                            peakLevelNormalized = reading.peakNormalized,
                            rmsDb = reading.rmsDb,
                            isClipWarning = reading.isClipping || reading.rmsDb > -1.0f
                        )
                    )
                }
            }
        }
    }

    fun onPermissionsGranted() {
        if (hasPermissions) return
        hasPermissions = true
        externalMicManager.startMonitoring()
        audioPipeline.startCapture()
        openActiveCamera()
    }

    fun onResume() {
        if (!hasPermissions) return
        externalMicManager.startMonitoring()
        audioPipeline.startCapture()
        refreshFreeStorage()
        if (activeSurfaceTexture != null) {
            openActiveCamera()
        }
    }

    fun onPause() {
        cancelCountdown()
        if (_uiState.value.isRecording) {
            stopRecording()
        }
        cameraController.closeCamera()
        audioPipeline.stopCapture()
        externalMicManager.stopMonitoring()
    }

    fun onPreviewSurfaceReady(surface: Surface, width: Int, height: Int) {
        glRenderer.updateColorGrade(_uiState.value.colorGrade)
        glRenderer.updateBgStudio(_uiState.value.bgStudio)
        glRenderer.updateZebraEnabled(_uiState.value.overlays.zebraStripesEnabled)
        glRenderer.start(surface, width, height)
    }

    fun onPreviewSurfaceChanged(width: Int, height: Int) {
        glRenderer.resizeDisplay(width, height)
    }

    fun onPreviewSurfaceDestroyed() {
        cancelCountdown()
        if (_uiState.value.isRecording) {
            stopRecording()
        }
        cameraController.closeCamera()
        activeSurfaceTexture = null
        glRenderer.release()
    }

    private fun openActiveCamera() {
        val st = activeSurfaceTexture ?: return
        if (!hasPermissions) return
        val state = _uiState.value
        cameraController.openCamera(
            surfaceTexture = st,
            facing = state.camera.facing,
            fps = state.videoQuality.fps,
            state = state.camera,
            enableSegmentation = state.bgStudio.segmentationEnabled,
            enableHistogram = state.overlays.histogramEnabled
        )
    }

    // --- Theme, Clean Preview & Solo-Shoot Countdown ---

    fun toggleGlassTheme() {
        val next = if (_uiState.value.glassTheme == AppGlassTheme.OBSIDIAN_BLACK) {
            AppGlassTheme.PEARL_WHITE
        } else {
            AppGlassTheme.OBSIDIAN_BLACK
        }
        _uiState.update { it.copy(glassTheme = next) }
        showBanner("${next.label} Glass Theme")
    }

    fun toggleCleanPreviewMode() {
        _uiState.update {
            val next = !it.isCleanPreviewMode
            it.copy(isCleanPreviewMode = next, activeTab = if (next) null else it.activeTab)
        }
    }

    fun cycleCountdownTimer() {
        val next = when (_uiState.value.countdownOptionSec) {
            0 -> 3
            3 -> 5
            5 -> 10
            else -> 0
        }
        _uiState.update { it.copy(countdownOptionSec = next) }
        showBanner(if (next == 0) "Countdown Timer: OFF" else "Countdown Timer: ${next}s")
    }

    // --- Recording Pipeline ---

    fun toggleRecording() {
        if (_uiState.value.activeCountdownSec != null) {
            cancelCountdown()
            showBanner("Countdown canceled")
            return
        }
        if (_uiState.value.isRecording) {
            stopRecording()
        } else {
            val delaySec = _uiState.value.countdownOptionSec
            if (delaySec > 0) {
                startCountdownThenRecord(delaySec)
            } else {
                startRecording()
            }
        }
    }

    private fun startCountdownThenRecord(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (remaining in seconds downTo 1) {
                _uiState.update { it.copy(activeCountdownSec = remaining) }
                delay(1000L)
            }
            _uiState.update { it.copy(activeCountdownSec = null) }
            startRecording()
        }
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        _uiState.update { it.copy(activeCountdownSec = null) }
    }

    private fun startRecording() {
        val quality = _uiState.value.videoQuality
        try {
            val encoderSurface = videoRecorder.start(quality)
            audioPipeline.setPcmSink { data, length, timestampUs ->
                videoRecorder.feedAudioPcm(data, length, timestampUs)
            }
            glRenderer.attachEncoderSurface(encoderSurface, quality.width, quality.height)
            _uiState.update { state ->
                val shouldPlayPrompter = state.teleprompter.enabled && state.teleprompter.autoStartOnRecord
                state.copy(
                    isRecording = true,
                    recordingElapsedSec = 0L,
                    teleprompter = if (shouldPlayPrompter) state.teleprompter.copy(isPlaying = true) else state.teleprompter
                )
            }
            startRecordingTimer()
        } catch (e: Exception) {
            audioPipeline.setPcmSink(null)
            glRenderer.detachEncoderSurface()
            showBanner("Recording failed: ${e.localizedMessage ?: "codec error"}")
        }
    }

    private fun stopRecording() {
        timerJob?.cancel()
        timerJob = null
        audioPipeline.setPcmSink(null)
        glRenderer.detachEncoderSurface()

        viewModelScope.launch(Dispatchers.IO) {
            val savedUri = videoRecorder.stop()
            _uiState.update { state ->
                state.copy(
                    isRecording = false,
                    recordingElapsedSec = 0L,
                    lastRecordedUri = savedUri ?: state.lastRecordedUri,
                    teleprompter = state.teleprompter.copy(isPlaying = false)
                )
            }
            refreshFreeStorage()
            if (savedUri != null) {
                showBanner("Saved to Movies/CineProCam")
            }
        }
    }

    private fun startRecordingTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _uiState.update { it.copy(recordingElapsedSec = it.recordingElapsedSec + 1L) }
            }
        }
    }

    // --- Dock Tabs & Overlays ---

    fun toggleTab(tab: ProDockTab) {
        _uiState.update { state ->
            state.copy(activeTab = if (state.activeTab == tab) null else tab)
        }
    }

    fun closeActiveTab() {
        _uiState.update { it.copy(activeTab = null) }
    }

    fun toggleZebraStripes() {
        val next = !_uiState.value.overlays.zebraStripesEnabled
        _uiState.update { it.copy(overlays = it.overlays.copy(zebraStripesEnabled = next)) }
        glRenderer.updateZebraEnabled(next)
    }

    fun toggleReelsSafeZone() {
        _uiState.update {
            it.copy(overlays = it.overlays.copy(reelsSafeZoneEnabled = !it.overlays.reelsSafeZoneEnabled))
        }
    }

    fun toggleRuleOfThirds() {
        _uiState.update {
            it.copy(overlays = it.overlays.copy(ruleOfThirdsEnabled = !it.overlays.ruleOfThirdsEnabled))
        }
    }

    fun toggleHistogram() {
        val next = !_uiState.value.overlays.histogramEnabled
        _uiState.update { it.copy(overlays = it.overlays.copy(histogramEnabled = next)) }
        cameraController.setHistogramEnabled(next)
    }

    // --- Camera2 Manual Pro Controls & Smooth Zoom ---

    fun flipCamera() {
        if (_uiState.value.isRecording) {
            showBanner("Stop recording before switching lenses")
            return
        }
        val nextFacing = if (_uiState.value.camera.facing == CameraFacing.FRONT) {
            CameraFacing.BACK
        } else {
            CameraFacing.FRONT
        }
        _uiState.update {
            it.copy(
                camera = it.camera.copy(
                    facing = nextFacing,
                    torchEnabled = false,
                    aeAfLocked = false,
                    zoomRatio = 1.0f
                )
            )
        }
        openActiveCamera()
    }

    fun setZoomRatio(zoom: Float) {
        val maxZ = _uiState.value.camera.maxZoomRatio
        updateCameraManual { it.copy(zoomRatio = zoom.coerceIn(1.0f, maxZ)) }
    }

    fun applyPinchZoomFactor(scaleFactor: Float) {
        val current = _uiState.value.camera.zoomRatio
        val maxZ = _uiState.value.camera.maxZoomRatio
        val next = (current * scaleFactor).coerceIn(1.0f, maxZ)
        updateCameraManual { it.copy(zoomRatio = next) }
    }

    fun onTapToFocus(normX: Float, normY: Float) {
        cameraController.triggerTapToFocus(normX, normY)
        val triggerId = System.currentTimeMillis()
        _uiState.update {
            it.copy(focusIndicator = FocusIndicatorState(visible = true, x = normX, y = normY, triggerId = triggerId))
        }
        focusHideJob?.cancel()
        focusHideJob = viewModelScope.launch {
            delay(2200L)
            if (!_uiState.value.camera.aeAfLocked) {
                _uiState.update { it.copy(focusIndicator = it.focusIndicator.copy(visible = false)) }
            }
        }
    }

    fun setEvCompensation(ev: Float) = updateCameraManual { it.copy(evCompensation = ev) }
    fun setManualExposure(enabled: Boolean) = updateCameraManual { it.copy(isManualExposure = enabled) }
    fun setIso(iso: Int) = updateCameraManual { it.copy(iso = iso) }
    fun setShutterSpeedNs(ns: Long) = updateCameraManual { it.copy(shutterSpeedNs = ns) }
    fun setManualWhiteBalance(enabled: Boolean) = updateCameraManual { it.copy(isManualWhiteBalance = enabled) }
    fun setKelvin(kelvin: Int) = updateCameraManual { it.copy(kelvin = kelvin) }
    fun setTint(tint: Float) = updateCameraManual { it.copy(tint = tint) }
    fun toggleAeAfLock() = updateCameraManual { it.copy(aeAfLocked = !it.aeAfLocked) }
    fun setTorchEnabled(enabled: Boolean) = updateCameraManual { it.copy(torchEnabled = enabled) }
    fun setTorchLevel(level: Int) = updateCameraManual { it.copy(torchLevel = level, torchEnabled = true) }

    fun setTargetFps(fps: Int) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(videoQuality = it.videoQuality.copy(fps = fps)) }
        cameraController.updateTargetFps(fps)
    }

    fun setBitrateMbps(mbps: Int) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(videoQuality = it.videoQuality.copy(bitrateMbps = mbps)) }
    }

    private fun updateCameraManual(transform: (com.cinepro.cam.model.CameraManualState) -> com.cinepro.cam.model.CameraManualState) {
        var updated = _uiState.value.camera
        _uiState.update { state ->
            updated = transform(state.camera)
            state.copy(camera = updated, activePresetId = null)
        }
        cameraController.updateManualState(updated)
    }

    // --- Front Camera RGB Screen-Edge Light ---

    fun setRgbLightEnabled(enabled: Boolean) = _uiState.update { it.copy(rgbLight = it.rgbLight.copy(enabled = enabled)) }
    fun setRgbLightMode(mode: RgbEdgeMode) = _uiState.update { it.copy(rgbLight = it.rgbLight.copy(mode = mode)) }
    fun setRgbPrimaryColor(color: Color) = _uiState.update { it.copy(rgbLight = it.rgbLight.copy(primaryColor = color)) }
    fun setRgbSecondaryColor(color: Color) = _uiState.update { it.copy(rgbLight = it.rgbLight.copy(secondaryColor = color)) }
    fun setRgbCornerColor(cornerIndex: Int, color: Color) {
        _uiState.update { state ->
            val rgb = state.rgbLight
            val next = when (cornerIndex) {
                0 -> rgb.copy(topLeftColor = color)
                1 -> rgb.copy(topRightColor = color)
                2 -> rgb.copy(bottomLeftColor = color)
                else -> rgb.copy(bottomRightColor = color)
            }
            state.copy(rgbLight = next)
        }
    }
    fun setRgbBorderThickness(dp: Float) = _uiState.update { it.copy(rgbLight = it.rgbLight.copy(borderThicknessDp = dp)) }
    fun setRgbCornerSpread(spread: Float) = _uiState.update { it.copy(rgbLight = it.rgbLight.copy(cornerGlowSpread = spread)) }
    fun setRgbSoftnessOpacity(opacity: Float) = _uiState.update { it.copy(rgbLight = it.rgbLight.copy(softnessOpacity = opacity)) }

    // --- Live Virtual Background Studio (ML Kit + OpenGL ES) ---

    fun setSegmentationEnabled(enabled: Boolean) {
        segmentationEngine.setEnabled(enabled)
        cameraController.setSegmentationEnabled(enabled)
        updateBgStudio { it.copy(segmentationEnabled = enabled) }
    }

    fun selectSpotlight(index: Int) = updateBgStudio { it.copy(selectedSpotIndex = index.coerceIn(0, 1)) }
    fun setSpotlightEnabled(index: Int, enabled: Boolean) = updateBgStudio { bg ->
        if (index == 0) bg.copy(spot1 = bg.spot1.copy(enabled = enabled))
        else bg.copy(spot2 = bg.spot2.copy(enabled = enabled))
    }
    fun moveSpotlight(index: Int, normX: Float, normY: Float) = updateBgStudio { bg ->
        if (index == 0) bg.copy(spot1 = bg.spot1.copy(x = normX, y = normY))
        else bg.copy(spot2 = bg.spot2.copy(x = normX, y = normY))
    }
    fun setSpotlightColor(index: Int, color: Color) = updateBgStudio { bg ->
        if (index == 0) bg.copy(spot1 = bg.spot1.copy(color = color))
        else bg.copy(spot2 = bg.spot2.copy(color = color))
    }
    fun setSpotlightRadius(index: Int, radius: Float) = updateBgStudio { bg ->
        if (index == 0) bg.copy(spot1 = bg.spot1.copy(radius = radius))
        else bg.copy(spot2 = bg.spot2.copy(radius = radius))
    }
    fun setSpotlightIntensity(index: Int, intensity: Float) = updateBgStudio { bg ->
        if (index == 0) bg.copy(spot1 = bg.spot1.copy(intensity = intensity))
        else bg.copy(spot2 = bg.spot2.copy(intensity = intensity))
    }
    fun setRimLightIntensity(intensity: Float) = updateBgStudio { it.copy(rimLightIntensity = intensity) }

    private fun updateBgStudio(transform: (com.cinepro.cam.model.BgStudioState) -> com.cinepro.cam.model.BgStudioState) {
        var updated = _uiState.value.bgStudio
        _uiState.update { state ->
            updated = transform(state.bgStudio)
            state.copy(bgStudio = updated)
        }
        glRenderer.updateBgStudio(updated)
    }

    // --- Cinema Color Grading ---

    fun setCinemaLook(look: CinemaLook) = updateColorGrade { it.copy(look = look) }
    fun setHighlightsRecovery(value: Float) = updateColorGrade { it.copy(highlightsRecovery = value) }
    fun setShadowsLift(value: Float) = updateColorGrade { it.copy(shadowsLift = value) }
    fun setContrast(value: Float) = updateColorGrade { it.copy(contrast = value) }
    fun setSaturation(value: Float) = updateColorGrade { it.copy(saturation = value) }
    fun setSharpness(value: Float) = updateColorGrade { it.copy(sharpness = value) }
    fun resetColorGrading() = updateColorGrade { ColorGradeState() }

    private fun updateColorGrade(transform: (ColorGradeState) -> ColorGradeState) {
        var updated = _uiState.value.colorGrade
        _uiState.update { state ->
            updated = transform(state.colorGrade)
            state.copy(colorGrade = updated, activePresetId = null)
        }
        glRenderer.updateColorGrade(updated)
    }

    // --- External Microphone Controls ---

    fun setAutoLockExternalMic(enabled: Boolean) = externalMicManager.setAutoLockExternal(enabled)
    fun lockSpecificMic(deviceId: Int) = externalMicManager.lockSpecificMic(deviceId)
    fun refreshMicrophones() {
        externalMicManager.refreshDevices()
        showBanner("Scanned audio inputs")
    }
    fun setMicGainBoost(db: Float) {
        audioPipeline.updateGainBoostDb(db)
        _uiState.update { it.copy(audio = it.audio.copy(gainBoostDb = db)) }
    }
    fun setNoiseSuppression(enabled: Boolean) {
        val agc = _uiState.value.audio.autoGainControlEnabled
        audioPipeline.updateEffects(noiseSuppression = enabled, autoGainControl = agc)
        _uiState.update { it.copy(audio = it.audio.copy(noiseSuppressionEnabled = enabled)) }
    }
    fun setAutoGainControl(enabled: Boolean) {
        val ns = _uiState.value.audio.noiseSuppressionEnabled
        audioPipeline.updateEffects(noiseSuppression = ns, autoGainControl = enabled)
        _uiState.update { it.copy(audio = it.audio.copy(autoGainControlEnabled = enabled)) }
    }

    // --- Glass Teleprompter Controls ---

    fun setTeleprompterEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(teleprompter = it.teleprompter.copy(enabled = enabled, isPlaying = if (!enabled) false else it.teleprompter.isPlaying))
        }
    }
    fun setTeleprompterScript(script: String) = _uiState.update { it.copy(teleprompter = it.teleprompter.copy(script = script)) }
    fun toggleTeleprompterPlay() = _uiState.update {
        it.copy(teleprompter = it.teleprompter.copy(enabled = true, isPlaying = !it.teleprompter.isPlaying))
    }
    fun resetTeleprompterScroll() = _uiState.update {
        it.copy(teleprompter = it.teleprompter.copy(resetSignal = System.currentTimeMillis(), isPlaying = false))
    }
    fun setTeleprompterAutoStart(enabled: Boolean) = _uiState.update { it.copy(teleprompter = it.teleprompter.copy(autoStartOnRecord = enabled)) }
    fun setTeleprompterSpeed(speed: Float) = _uiState.update { it.copy(teleprompter = it.teleprompter.copy(scrollSpeed = speed)) }
    fun setTeleprompterFontSize(sizeSp: Float) = _uiState.update { it.copy(teleprompter = it.teleprompter.copy(fontSizeSp = sizeSp)) }
    fun setTeleprompterOpacity(opacity: Float) = _uiState.update { it.copy(teleprompter = it.teleprompter.copy(boxOpacity = opacity)) }
    fun setTeleprompterMirror(mirror: Boolean) = _uiState.update { it.copy(teleprompter = it.teleprompter.copy(mirrorText = mirror)) }

    // --- 1-Tap Custom Presets Manager ---

    fun applyPreset(preset: CinemaPreset) {
        val current = _uiState.value
        val updatedCam = current.camera.copy(
            evCompensation = preset.evCompensation.coerceIn(current.camera.evMin, current.camera.evMax),
            isManualExposure = preset.isManualExposure,
            iso = preset.iso.coerceIn(current.camera.isoMin, current.camera.isoMax),
            shutterSpeedNs = preset.shutterSpeedNs.coerceIn(current.camera.shutterMinNs, current.camera.shutterMaxNs),
            isManualWhiteBalance = preset.isManualWhiteBalance,
            kelvin = preset.kelvin,
            tint = preset.tint
        )
        val updatedGrade = current.colorGrade.copy(
            look = preset.look,
            highlightsRecovery = preset.highlightsRecovery,
            shadowsLift = preset.shadowsLift,
            contrast = preset.contrast,
            saturation = preset.saturation,
            sharpness = preset.sharpness
        )
        val updatedRgb = current.rgbLight.copy(
            enabled = preset.rgbEnabled,
            mode = preset.rgbMode,
            primaryColor = Color(preset.rgbPrimaryArgb),
            secondaryColor = Color(preset.rgbSecondaryArgb)
        )

        externalMicManager.setAutoLockExternal(preset.autoLockExternalMic)
        audioPipeline.updateGainBoostDb(preset.micGainBoostDb)
        audioPipeline.updateEffects(preset.noiseSuppressionEnabled, current.audio.autoGainControlEnabled)
        cameraController.updateManualState(updatedCam)
        glRenderer.updateColorGrade(updatedGrade)

        _uiState.update { state ->
            state.copy(
                camera = updatedCam,
                colorGrade = updatedGrade,
                rgbLight = updatedRgb,
                overlays = state.overlays.copy(reelsSafeZoneEnabled = preset.reelsSafeZoneEnabled),
                audio = state.audio.copy(
                    autoLockExternalMic = preset.autoLockExternalMic,
                    gainBoostDb = preset.micGainBoostDb,
                    noiseSuppressionEnabled = preset.noiseSuppressionEnabled
                ),
                activePresetId = preset.id
            )
        }
        showBanner("Applied: ${preset.name}")
    }

    fun saveCurrentAsPreset(name: String) {
        val updatedList = presetManager.saveCurrentAsPreset(name, _uiState.value)
        _uiState.update { it.copy(presets = updatedList, activePresetId = updatedList.lastOrNull()?.id) }
        showBanner("Saved preset: $name")
    }

    fun deleteCustomPreset(id: String) {
        val updatedList = presetManager.deleteCustomPreset(id)
        _uiState.update { state ->
            state.copy(
                presets = updatedList,
                activePresetId = if (state.activePresetId == id) null else state.activePresetId
            )
        }
        showBanner("Preset deleted")
    }

    // --- Utilities ---

    private fun refreshFreeStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val stat = StatFs(Environment.getDataDirectory().path)
                val freeGb = stat.availableBytes / (1024f * 1024f * 1024f)
                _uiState.update { it.copy(freeStorageGb = freeGb) }
            } catch (_: Exception) {
            }
        }
    }

    private fun loadLatestRecordedVideoUri() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val projection = arrayOf(MediaStore.Video.Media._ID)
                val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
                appContext.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    sortOrder
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(0)
                        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        _uiState.update { it.copy(lastRecordedUri = uri) }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun showBanner(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
        bannerHideJob?.cancel()
        bannerHideJob = viewModelScope.launch {
            delay(2400L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        countdownJob?.cancel()
        focusHideJob?.cancel()
        bannerHideJob?.cancel()
        if (_uiState.value.isRecording) {
            videoRecorder.stop()
        }
        cameraController.stopThread()
        audioPipeline.stopCapture()
        externalMicManager.stopMonitoring()
        segmentationEngine.release()
        glRenderer.release()
    }
}
