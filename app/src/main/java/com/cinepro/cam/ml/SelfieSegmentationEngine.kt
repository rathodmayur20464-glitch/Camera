package com.cinepro.cam.ml

import android.media.Image
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class SegmentationMaskFrame(
    val width: Int,
    val height: Int,
    val maskBytes: ByteArray
)

/**
 * 100% offline on-device ML Kit Selfie Segmentation engine running in STREAM_MODE
 * on a dedicated background thread with frame-drop protection and temporal smoothing.
 */
class SelfieSegmentationEngine(
    private val onMaskReady: (SegmentationMaskFrame) -> Unit
) {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "CinePro-MLKitSeg").apply { priority = Thread.NORM_PRIORITY - 1 }
    }

    private val isProcessing = AtomicBoolean(false)
    private val isEnabled = AtomicBoolean(false)

    @Volatile
    private var segmenter: Segmenter? = null

    private var smoothedMask: FloatArray? = null
    private var outputBytes: ByteArray? = null

    fun setEnabled(enabled: Boolean) {
        val prev = isEnabled.getAndSet(enabled)
        if (enabled && !prev) {
            ensureSegmenterInitialized()
        } else if (!enabled && prev) {
            smoothedMask = null
        }
    }

    private fun ensureSegmenterInitialized() {
        if (segmenter != null) return
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .build()
        segmenter = Segmentation.getClient(options)
    }

    /**
     * Consumes a Camera2 YUV [Image] and always closes it (either immediately if busy/disabled,
     * or once ML Kit finishes inference).
     */
    fun processCameraImage(image: Image, rotationDegrees: Int) {
        if (!isEnabled.get()) {
            image.close()
            return
        }
        val activeSegmenter = segmenter
        if (activeSegmenter == null || !isProcessing.compareAndSet(false, true)) {
            image.close()
            return
        }

        val inputImage = try {
            InputImage.fromMediaImage(image, rotationDegrees)
        } catch (_: Exception) {
            image.close()
            isProcessing.set(false)
            return
        }

        activeSegmenter.process(inputImage)
            .addOnSuccessListener(executor) { segmentationMask ->
                try {
                    val width = segmentationMask.width
                    val height = segmentationMask.height
                    val pixelCount = width * height
                    val floatBuf = segmentationMask.buffer
                    floatBuf.rewind()

                    var prev = smoothedMask
                    if (prev == null || prev.size != pixelCount) {
                        prev = FloatArray(pixelCount)
                        smoothedMask = prev
                    }

                    var bytes = outputBytes
                    if (bytes == null || bytes.size != pixelCount) {
                        bytes = ByteArray(pixelCount)
                        outputBytes = bytes
                    }

                    // Temporal EMA smoothing (0.65 current + 0.35 previous) eliminates mask flicker
                    val alpha = 0.65f
                    val invAlpha = 1f - alpha
                    for (i in 0 until pixelCount) {
                        val rawConfidence = floatBuf.float.coerceIn(0f, 1f)
                        val smooth = rawConfidence * alpha + prev[i] * invAlpha
                        prev[i] = smooth
                        bytes[i] = (smooth * 255f).toInt().coerceIn(0, 255).toByte()
                    }

                    onMaskReady(SegmentationMaskFrame(width, height, bytes.copyOf()))
                } catch (_: Exception) {
                }
            }
            .addOnCompleteListener {
                try {
                    image.close()
                } catch (_: Exception) {
                }
                isProcessing.set(false)
            }
    }

    fun release() {
        isEnabled.set(false)
        try {
            segmenter?.close()
        } catch (_: Exception) {
        }
        segmenter = null
        executor.shutdownNow()
    }
}
