package com.cinepro.cam.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import com.cinepro.cam.model.CameraFacing
import com.cinepro.cam.model.CameraManualState
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

data class CameraHardwareCapabilities(
    val evMin: Float,
    val evMax: Float,
    val evStep: Float,
    val isoMin: Int,
    val isoMax: Int,
    val shutterMinNs: Long,
    val shutterMaxNs: Long,
    val supportsTorch: Boolean,
    val supportsTorchStrength: Boolean,
    val maxTorchStrength: Int,
    val maxZoomRatio: Float,
    val sensorOrientation: Int,
    val isFrontFacing: Boolean
)

/**
 * Production Camera2 Pro Engine engineered to eliminate Oppo/ColorOS night overexposure,
 * indoor 50Hz LED flicker, and unwanted vendor beauty smoothing.
 * Supports smooth optical/digital zoom (CONTROL_ZOOM_RATIO API 30+ / SCALER_CROP_REGION fallback)
 * and real-time 24-bin luma exposure histogram sampling.
 */
class Camera2ProController(
    private val context: Context,
    private val onCapabilitiesUpdated: (CameraHardwareCapabilities) -> Unit,
    private val onSegmentationFrame: (image: Image, rotationDegrees: Int, isFrontFacing: Boolean) -> Unit,
    private val onHistogramUpdated: (List<Float>) -> Unit,
    private val onCameraError: (String) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var analysisReader: ImageReader? = null

    private var currentCameraId: String? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var activeSurfaceTexture: SurfaceTexture? = null

    @Volatile
    private var manualState: CameraManualState = CameraManualState()

    @Volatile
    private var targetFps: Int = 30

    @Volatile
    private var segmentationEnabled: Boolean = false

    @Volatile
    private var histogramEnabled: Boolean = true

    @Volatile
    private var activeFocusRect: MeteringRectangle? = null

    private var lastHistogramEmitMs: Long = 0L

    fun startThread() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("CinePro-Camera2").apply { start() }
            cameraHandler = Handler(cameraThread!!.looper)
        }
    }

    fun stopThread() {
        closeCamera()
        cameraThread?.quitSafely()
        try {
            cameraThread?.join(500)
        } catch (_: InterruptedException) {
        }
        cameraThread = null
        cameraHandler = null
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        surfaceTexture: SurfaceTexture,
        facing: CameraFacing,
        fps: Int,
        state: CameraManualState,
        enableSegmentation: Boolean,
        enableHistogram: Boolean
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            onCameraError("Camera permission required")
            return
        }

        startThread()
        activeSurfaceTexture = surfaceTexture
        manualState = state.copy(facing = facing)
        targetFps = fps
        segmentationEnabled = enableSegmentation
        histogramEnabled = enableHistogram
        activeFocusRect = null

        cameraHandler?.post {
            closeCameraInternal()

            val cameraId = findCameraId(facing)
            if (cameraId == null) {
                onCameraError("Requested camera not available")
                return@post
            }

            currentCameraId = cameraId
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            currentCharacteristics = characteristics

            val capabilities = extractCapabilities(characteristics)
            onCapabilitiesUpdated(capabilities)

            val previewSize = chooseOptimalSize(characteristics, 1920, 1080)
            surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
            previewSurface = Surface(surfaceTexture)

            setupAnalysisReader(characteristics)

            try {
                cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraDevice = camera
                        createCaptureSessionInternal()
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (cameraDevice == camera) cameraDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (cameraDevice == camera) cameraDevice = null
                        onCameraError("Camera2 hardware error ($error)")
                    }
                }, cameraHandler)
            } catch (e: Exception) {
                onCameraError("Failed to open camera: ${e.localizedMessage ?: "unknown"}")
            }
        }
    }

    fun closeCamera() {
        val handler = cameraHandler
        if (handler != null) {
            handler.post { closeCameraInternal() }
        } else {
            closeCameraInternal()
        }
    }

    fun updateManualState(newState: CameraManualState) {
        val prevTorchEnabled = manualState.torchEnabled
        val prevTorchLevel = manualState.torchLevel
        manualState = newState

        cameraHandler?.post {
            if (newState.facing == CameraFacing.BACK &&
                (prevTorchEnabled != newState.torchEnabled || prevTorchLevel != newState.torchLevel)
            ) {
                applyTorchControl(newState.torchEnabled, newState.torchLevel)
            }
            applyRepeatingRequest()
        }
    }

    fun updateTargetFps(fps: Int) {
        targetFps = fps
        cameraHandler?.post {
            applyRepeatingRequest()
        }
    }

    fun setSegmentationEnabled(enabled: Boolean) {
        if (segmentationEnabled == enabled) return
        val wasReaderActive = segmentationEnabled || histogramEnabled
        segmentationEnabled = enabled
        val isReaderActive = segmentationEnabled || histogramEnabled
        cameraHandler?.post {
            if (wasReaderActive != isReaderActive && cameraDevice != null && activeSurfaceTexture != null) {
                createCaptureSessionInternal()
            } else {
                applyRepeatingRequest()
            }
        }
    }

    fun setHistogramEnabled(enabled: Boolean) {
        if (histogramEnabled == enabled) return
        val wasReaderActive = segmentationEnabled || histogramEnabled
        histogramEnabled = enabled
        val isReaderActive = segmentationEnabled || histogramEnabled
        cameraHandler?.post {
            if (wasReaderActive != isReaderActive && cameraDevice != null && activeSurfaceTexture != null) {
                createCaptureSessionInternal()
            }
        }
    }

    fun triggerTapToFocus(normX: Float, normY: Float) {
        cameraHandler?.post {
            val characteristics = currentCharacteristics ?: return@post
            val sensorRect = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return@post
            val isFront = characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT

            val sensorX = (normY.coerceIn(0f, 1f) * sensorRect.width()).roundToInt()
            val mappedY = if (isFront) normX else (1f - normX)
            val sensorY = (mappedY.coerceIn(0f, 1f) * sensorRect.height()).roundToInt()

            val halfSize = (minOf(sensorRect.width(), sensorRect.height()) * 0.09f).roundToInt()
            val focusBounds = Rect(
                (sensorX - halfSize).coerceIn(0, sensorRect.width() - 1),
                (sensorY - halfSize).coerceIn(0, sensorRect.height() - 1),
                (sensorX + halfSize).coerceIn(1, sensorRect.width()),
                (sensorY + halfSize).coerceIn(1, sensorRect.height())
            )
            activeFocusRect = MeteringRectangle(focusBounds, MeteringRectangle.METERING_WEIGHT_MAX - 1)

            val device = cameraDevice ?: return@post
            val session = captureSession ?: return@post
            try {
                val triggerBuilder = buildBaseRequest(device) ?: return@post
                triggerBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                session.capture(triggerBuilder.build(), null, cameraHandler)
                applyRepeatingRequest()
            } catch (_: Exception) {
            }
        }
    }

    private fun closeCameraInternal() {
        try {
            captureSession?.stopRepeating()
        } catch (_: Exception) {
        }
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null

        try {
            analysisReader?.close()
        } catch (_: Exception) {
        }
        analysisReader = null

        try {
            previewSurface?.release()
        } catch (_: Exception) {
        }
        previewSurface = null
    }

    private fun setupAnalysisReader(characteristics: CameraCharacteristics) {
        analysisReader?.close()
        analysisReader = null

        val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val isFront = characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT

        // Lightweight 480x360 YUV stream powers both on-device ML Kit Segmentation and live 24-bin Histogram
        val reader = ImageReader.newInstance(480, 360, ImageFormat.YUV_420_888, 2)
        reader.setOnImageAvailableListener({ imgReader ->
            val image = imgReader.acquireLatestImage() ?: return@setOnImageAvailableListener

            if (histogramEnabled) {
                val now = System.currentTimeMillis()
                if (now - lastHistogramEmitMs >= 160L) {
                    lastHistogramEmitMs = now
                    computeAndEmitLumaHistogram(image)
                }
            }

            if (segmentationEnabled) {
                onSegmentationFrame(image, sensorOrientation, isFront)
            } else {
                image.close()
            }
        }, cameraHandler)
        analysisReader = reader
    }

    private fun computeAndEmitLumaHistogram(image: Image) {
        try {
            val yPlane = image.planes.firstOrNull() ?: return
            val buf = yPlane.buffer
            val rowStride = yPlane.rowStride
            val width = image.width
            val height = image.height
            val bins = IntArray(24)
            var maxCount = 1

            var row = 0
            while (row < height) {
                val rowOffset = row * rowStride
                var col = 0
                while (col < width) {
                    val idx = rowOffset + col
                    if (idx < buf.limit()) {
                        val luma = buf.get(idx).toInt() and 0xFF
                        val binIdx = ((luma * 24) / 256).coerceIn(0, 23)
                        val c = ++bins[binIdx]
                        if (c > maxCount) maxCount = c
                    }
                    col += 16
                }
                row += 16
            }

            val normalized = List(24) { i -> (bins[i].toFloat() / maxCount.toFloat()).coerceIn(0f, 1f) }
            onHistogramUpdated(normalized)
        } catch (_: Exception) {
        }
    }

    private fun createCaptureSessionInternal() {
        val device = cameraDevice ?: return
        val surface = previewSurface ?: return

        try {
            captureSession?.close()
            captureSession = null
        } catch (_: Exception) {
        }

        val targets = mutableListOf(surface)
        if (segmentationEnabled || histogramEnabled) {
            analysisReader?.surface?.let { targets.add(it) }
        }

        val stateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (cameraDevice == null) return
                captureSession = session
                applyRepeatingRequest()
                if (manualState.facing == CameraFacing.BACK && manualState.torchEnabled) {
                    applyTorchControl(true, manualState.torchLevel)
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                onCameraError("Failed to configure Camera2 session")
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val configs = targets.map { OutputConfiguration(it) }
                val sessionConfig = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    configs,
                    { runnable -> cameraHandler?.post(runnable) },
                    stateCallback
                )
                device.createCaptureSession(sessionConfig)
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(targets, stateCallback, cameraHandler)
            }
        } catch (e: Exception) {
            onCameraError("Session creation error: ${e.localizedMessage ?: "unknown"}")
        }
    }

    private fun applyRepeatingRequest() {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val builder = buildBaseRequest(device) ?: return
        try {
            session.setRepeatingRequest(builder.build(), null, cameraHandler)
        } catch (_: Exception) {
        }
    }

    private fun buildBaseRequest(device: CameraDevice): CaptureRequest.Builder? {
        val surface = previewSurface ?: return null
        val characteristics = currentCharacteristics ?: return null
        val state = manualState

        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        builder.addTarget(surface)
        if (segmentationEnabled || histogramEnabled) {
            analysisReader?.surface?.let { builder.addTarget(it) }
        }

        // Disable vendor beauty/smoothing/face-detect pipelines
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_DISABLED)
        builder.set(CaptureRequest.CONTROL_EFFECT_MODE, CameraMetadata.CONTROL_EFFECT_MODE_OFF)
        builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF)
        builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
        builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)

        // Lock 50Hz Anti-Banding to eliminate Indian indoor LED/tubelight flicker at night
        val antiBandingModes = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES)
        if (antiBandingModes != null && antiBandingModes.contains(CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_50HZ)) {
            builder.set(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE, CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_50HZ)
        }

        // Video stabilization where supported
        val stabModes = characteristics.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
        if (stabModes != null && stabModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)) {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        }

        // Smooth Zoom Control (CONTROL_ZOOM_RATIO on API 30+, SCALER_CROP_REGION fallback on API 26-29)
        applyZoomToRequest(builder, characteristics, state.zoomRatio)

        // Target FPS range
        val bestFpsRange = chooseFpsRange(characteristics, targetFps)
        if (bestFpsRange != null) {
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestFpsRange)
        }

        // Exposure: Manual ISO + Shutter OR Auto with EV Compensation
        if (state.isManualExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val isoRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val clampedIso = if (isoRange != null) state.iso.coerceIn(isoRange.lower, isoRange.upper) else state.iso
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, clampedIso)

            val expRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val clampedExp = if (expRange != null) {
                state.shutterSpeedNs.coerceIn(expRange.lower, expRange.upper)
            } else {
                state.shutterSpeedNs
            }
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, clampedExp)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, state.aeAfLocked)

            val evRange = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val evStep = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f
            if (evRange != null && evStep > 0f) {
                val evIndex = (state.evCompensation / evStep).roundToInt()
                    .coerceIn(evRange.lower, evRange.upper)
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evIndex)
            }
        }

        // Manual White Balance (Kelvin 2800K - 7500K + Tint) via RggbChannelVector
        if (state.isManualWhiteBalance) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, kelvinAndTintToRggb(state.kelvin, state.tint))
            builder.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, IDENTITY_COLOR_TRANSFORM)
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AWB_LOCK, state.aeAfLocked)
        }

        // Autofocus & Tap-to-Focus Metering Region
        val afModes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        if (afModes != null && afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)) {
            if (state.aeAfLocked) {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            } else {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            }
        }

        val maxAfRegions = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val maxAeRegions = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
        activeFocusRect?.let { rect ->
            if (maxAfRegions > 0) builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(rect))
            if (maxAeRegions > 0 && !state.isManualExposure) {
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(rect))
            }
        }

        if (state.facing == CameraFacing.BACK) {
            val flashMode = if (state.torchEnabled) {
                CameraMetadata.FLASH_MODE_TORCH
            } else {
                CameraMetadata.FLASH_MODE_OFF
            }
            builder.set(CaptureRequest.FLASH_MODE, flashMode)
        }

        return builder
    }

    private fun applyZoomToRequest(
        builder: CaptureRequest.Builder,
        characteristics: CameraCharacteristics,
        requestedZoom: Float
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zoomRange = characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zoomRange != null) {
                val clamped = requestedZoom.coerceIn(zoomRange.lower, zoomRange.upper)
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clamped)
                return
            }
        }

        // API 26-29 SCALER_CROP_REGION fallback
        val sensorRect = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val maxDigital = characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f
        val zoom = requestedZoom.coerceIn(1.0f, maxDigital.coerceAtLeast(1.0f))
        if (zoom <= 1.01f) {
            builder.set(CaptureRequest.SCALER_CROP_REGION, sensorRect)
            return
        }
        val cropW = (sensorRect.width() / zoom).roundToInt().coerceAtLeast(2)
        val cropH = (sensorRect.height() / zoom).roundToInt().coerceAtLeast(2)
        val left = (sensorRect.width() - cropW) / 2
        val top = (sensorRect.height() - cropH) / 2
        builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
    }

    private fun applyTorchControl(enabled: Boolean, level: Int) {
        val camId = currentCameraId ?: return
        val characteristics = currentCharacteristics ?: return
        val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        if (!hasFlash) return

        try {
            if (!enabled) {
                cameraManager.setTorchMode(camId, false)
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val maxStrength = characteristics.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
                if (maxStrength > 1) {
                    cameraManager.turnOnTorchWithStrengthLevel(camId, level.coerceIn(1, maxStrength))
                    return
                }
            }
            cameraManager.setTorchMode(camId, true)
        } catch (_: Exception) {
        }
    }

    private fun findCameraId(facing: CameraFacing): String? {
        val targetLens = if (facing == CameraFacing.FRONT) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        return cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.LENS_FACING) == targetLens
        }
    }

    private fun extractCapabilities(characteristics: CameraCharacteristics): CameraHardwareCapabilities {
        val evRange = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(-6, 6)
        val evStep = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f
        val isoRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) ?: Range(50, 3200)
        val expRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            ?: Range(1_000_000L, 100_000_000L)
        val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val maxTorchStrength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hasFlash) {
            characteristics.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
        } else {
            1
        }
        val maxZoom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper ?: 4.0f
        } else {
            characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4.0f
        }
        val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val isFront = characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT

        return CameraHardwareCapabilities(
            evMin = (evRange.lower * evStep).coerceAtLeast(-2.0f),
            evMax = (evRange.upper * evStep).coerceAtMost(2.0f),
            evStep = evStep,
            isoMin = isoRange.lower.coerceAtLeast(50),
            isoMax = isoRange.upper.coerceAtMost(6400),
            shutterMinNs = expRange.lower.coerceAtLeast(500_000L),
            shutterMaxNs = expRange.upper.coerceAtMost(250_000_000L),
            supportsTorch = hasFlash,
            supportsTorchStrength = maxTorchStrength > 1,
            maxTorchStrength = maxTorchStrength.coerceAtLeast(1),
            maxZoomRatio = maxZoom.coerceIn(1.0f, 8.0f),
            sensorOrientation = sensorOrientation,
            isFrontFacing = isFront
        )
    }

    private fun chooseOptimalSize(characteristics: CameraCharacteristics, targetW: Int, targetH: Int): Size {
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return Size(targetW, targetH)
        val sizes = map.getOutputSizes(SurfaceTexture::class.java) ?: return Size(targetW, targetH)

        val exact = sizes.firstOrNull { it.width == targetW && it.height == targetH }
        if (exact != null) return exact

        val aspect16x9 = sizes.filter {
            val ratio = it.width.toFloat() / it.height.toFloat()
            kotlin.math.abs(ratio - (16f / 9f)) < 0.08f && it.width <= 1920
        }.maxByOrNull { it.width * it.height }

        return aspect16x9 ?: sizes.minByOrNull {
            kotlin.math.abs(it.width - targetW) + kotlin.math.abs(it.height - targetH)
        } ?: Size(targetW, targetH)
    }

    private fun chooseFpsRange(characteristics: CameraCharacteristics, desiredFps: Int): Range<Int>? {
        val ranges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return null
        return ranges.firstOrNull { it.lower == desiredFps && it.upper == desiredFps }
            ?: ranges.filter { it.upper == desiredFps }.maxByOrNull { it.lower }
            ?: ranges.filter { it.upper >= 30 }.maxByOrNull { it.upper }
            ?: ranges.firstOrNull()
    }

    private fun kelvinAndTintToRggb(kelvin: Int, tint: Float): RggbChannelVector {
        val temp = (kelvin.coerceIn(2800, 7500)) / 100.0
        val red: Double
        val green: Double
        val blue: Double

        if (temp <= 66.0) {
            red = 255.0
            green = (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(0.0, 255.0)
            blue = if (temp <= 19.0) {
                0.0
            } else {
                (138.5177312231 * ln(temp - 10.0) - 305.0447927307).coerceIn(0.0, 255.0)
            }
        } else {
            red = (329.698727446 * (temp - 60.0).pow(-0.1332047592)).coerceIn(0.0, 255.0)
            green = (288.1221695283 * (temp - 60.0).pow(-0.0755148492)).coerceIn(0.0, 255.0)
            blue = 255.0
        }

        val tintScale = (1.0 - (tint.coerceIn(-50f, 50f) / 140.0)).toFloat().coerceIn(0.65f, 1.35f)
        val rGain = ((255.0 / red.coerceAtLeast(40.0)) * 1.45).toFloat().coerceIn(0.75f, 3.2f)
        val gGain = ((255.0 / green.coerceAtLeast(40.0)) * tintScale).toFloat().coerceIn(0.75f, 2.2f)
        val bGain = ((255.0 / blue.coerceAtLeast(40.0)) * 1.35).toFloat().coerceIn(0.75f, 3.2f)

        return RggbChannelVector(rGain, gGain, gGain, bGain)
    }

    companion object {
        private val IDENTITY_COLOR_TRANSFORM = ColorSpaceTransform(
            arrayOf(
                Rational(1, 1), Rational(0, 1), Rational(0, 1),
                Rational(0, 1), Rational(1, 1), Rational(0, 1),
                Rational(0, 1), Rational(0, 1), Rational(1, 1)
            )
        )
    }
}
