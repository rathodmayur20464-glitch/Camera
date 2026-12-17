package com.cinepro.cam.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import com.cinepro.cam.model.MicType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

data class AudioMeterReading(
    val rmsNormalized: Float = 0f,
    val peakNormalized: Float = 0f,
    val rmsDb: Float = -60f,
    val isClipping: Boolean = false
)

/**
 * Low-latency 48kHz 16-bit PCM capture engine built specifically to defeat OEM audio routing
 * overrides (such as Oppo ColorOS reverting to the internal mic).
 *
 * Uses [AudioRecord.setPreferredDevice], [AudioManager.setCommunicationDevice] (API 31+),
 * and [AudioManager.startBluetoothSco] (API 26-30) with software Gain Boost (0..+18dB),
 * optional [NoiseSuppressor] / [AutomaticGainControl], and live RMS metering.
 */
class AudioCapturePipeline(
    private val context: Context
) {
    companion object {
        const val SAMPLE_RATE_HZ = 48_000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val CHANNEL_COUNT = 1
        const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val BYTES_PER_SAMPLE = 2
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val isRunning = AtomicBoolean(false)

    @Volatile
    private var gainBoostDb: Float = 0f

    @Volatile
    private var noiseSuppressionEnabled: Boolean = true

    @Volatile
    private var agcEnabled: Boolean = false

    @Volatile
    private var preferredDevice: AudioDeviceInfo? = null

    @Volatile
    private var preferredMicType: MicType = MicType.INTERNAL

    @Volatile
    private var pcmSink: ((data: ByteArray, length: Int, timestampUs: Long) -> Unit)? = null

    private var captureThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var automaticGainControl: AutomaticGainControl? = null
    private var bluetoothScoActive = false
    private var communicationDeviceSet = false

    private val _meterReading = MutableStateFlow(AudioMeterReading())
    val meterReading: StateFlow<AudioMeterReading> = _meterReading.asStateFlow()

    fun setPcmSink(sink: ((data: ByteArray, length: Int, timestampUs: Long) -> Unit)?) {
        pcmSink = sink
    }

    fun updateGainBoostDb(db: Float) {
        gainBoostDb = db.coerceIn(0f, 18f)
    }

    fun updateEffects(noiseSuppression: Boolean, autoGainControl: Boolean) {
        noiseSuppressionEnabled = noiseSuppression
        agcEnabled = autoGainControl
        applyAudioEffectsLocked()
    }

    fun selectPreferredDevice(device: AudioDeviceInfo?, type: MicType) {
        val previousId = preferredDevice?.id
        val previousType = preferredMicType
        preferredDevice = device
        preferredMicType = type

        if (!isRunning.get()) return

        if (previousId != device?.id || previousType != type) {
            // Re-establish capture with fresh routing so OEM HAL immediately locks onto the new mic
            restartCapture()
        }
    }

    fun startCapture() {
        if (!hasAudioPermission()) return
        if (isRunning.getAndSet(true)) return
        launchCaptureThread()
    }

    fun stopCapture() {
        if (!isRunning.getAndSet(false)) return
        joinAndRelease()
    }

    private fun restartCapture() {
        stopCapture()
        startCapture()
    }

    private fun launchCaptureThread() {
        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            runCaptureLoop()
        }, "CinePro-AudioCapture").apply { start() }
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureLoop() {
        val targetDevice = preferredDevice
        val targetType = preferredMicType

        configureExternalRouting(targetDevice, targetType)

        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, CHANNEL_CONFIG, AUDIO_ENCODING)
            .coerceAtLeast(4096)
        val bufferSize = (minBuf * 2).coerceAtLeast(8192)

        val audioSource = when (targetType) {
            MicType.BLUETOOTH -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            MicType.USB, MicType.WIRED -> MediaRecorder.AudioSource.UNPROCESSED
            MicType.INTERNAL -> MediaRecorder.AudioSource.CAMCORDER
        }

        val record = buildAudioRecord(audioSource, bufferSize)
            ?: buildAudioRecord(MediaRecorder.AudioSource.MIC, bufferSize)

        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            releaseRouting()
            isRunning.set(false)
            return
        }

        audioRecord = record

        // Explicitly lock preferred hardware input device on AudioRecord
        if (targetDevice != null) {
            record.setPreferredDevice(targetDevice)
        }

        attachAudioEffects(record.audioSessionId)

        val readBytes = 2048
        val rawBuffer = ByteArray(readBytes)
        var smoothedPeak = 0f

        try {
            record.startRecording()

            // Re-assert preferred device right after startRecording() for Oppo ColorOS resilience
            if (targetDevice != null) {
                record.setPreferredDevice(targetDevice)
            }

            while (isRunning.get()) {
                val bytesRead = record.read(rawBuffer, 0, rawBuffer.size)
                if (bytesRead <= 0) continue

                val timestampUs = System.nanoTime() / 1000L
                val linearGain = if (gainBoostDb > 0.05f) {
                    10.0.pow((gainBoostDb / 20.0)).toFloat()
                } else {
                    1.0f
                }

                var sumSquares = 0.0
                var maxAbs = 0f
                var clippedSamples = 0
                val sampleCount = bytesRead / BYTES_PER_SAMPLE

                var i = 0
                while (i + 1 < bytesRead) {
                    val low = rawBuffer[i].toInt() and 0xFF
                    val high = rawBuffer[i + 1].toInt()
                    val sampleShort = (high shl 8) or low
                    var sampleNorm = sampleShort / 32768f

                    if (linearGain > 1.001f) {
                        val boosted = sampleNorm * linearGain
                        // Soft-knee limiter above 0.85 to preserve voice clarity without harsh digital clipping
                        sampleNorm = if (abs(boosted) > 0.85f) {
                            tanh(boosted.toDouble()).toFloat()
                        } else {
                            boosted
                        }
                        val outInt = (sampleNorm * 32767f).toInt().coerceIn(-32768, 32767)
                        rawBuffer[i] = (outInt and 0xFF).toByte()
                        rawBuffer[i + 1] = ((outInt shr 8) and 0xFF).toByte()
                    }

                    val absVal = abs(sampleNorm)
                    if (absVal > maxAbs) maxAbs = absVal
                    if (absVal >= 0.96f) clippedSamples++
                    sumSquares += (sampleNorm * sampleNorm).toDouble()
                    i += 2
                }

                // Forward processed PCM to video recorder muxer if actively recording
                pcmSink?.invoke(rawBuffer, bytesRead, timestampUs)

                // Compute smooth RMS dB and normalized VU meter level (-54dB .. 0dB -> 0..1)
                val rms = if (sampleCount > 0) sqrt(sumSquares / sampleCount).toFloat() else 0f
                val rmsDb = if (rms > 1e-6f) (20.0 * log10(rms.toDouble())).toFloat() else -60f
                val rmsNorm = ((rmsDb + 54f) / 54f).coerceIn(0f, 1f)
                val peakDb = if (maxAbs > 1e-6f) (20.0 * log10(maxAbs.toDouble())).toFloat() else -60f
                val peakNorm = ((peakDb + 54f) / 54f).coerceIn(0f, 1f)
                smoothedPeak = if (peakNorm >= smoothedPeak) peakNorm else (smoothedPeak * 0.90f)

                _meterReading.value = AudioMeterReading(
                    rmsNormalized = rmsNorm,
                    peakNormalized = smoothedPeak,
                    rmsDb = rmsDb.coerceIn(-60f, 0f),
                    isClipping = clippedSamples > 4
                )
            }
        } catch (_: Exception) {
            // Gracefully exit capture thread on device unplug or stop
        } finally {
            releaseAudioEffects()
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            } catch (_: Exception) {
            }
            try {
                record.release()
            } catch (_: Exception) {
            }
            audioRecord = null
            releaseRouting()
            _meterReading.value = AudioMeterReading()
        }
    }

    @SuppressLint("MissingPermission")
    private fun buildAudioRecord(source: Int, bufferSize: Int): AudioRecord? {
        return try {
            val format = AudioFormat.Builder()
                .setEncoding(AUDIO_ENCODING)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(CHANNEL_CONFIG)
                .build()
            AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .build()
        } catch (_: Exception) {
            null
        }
    }

    private fun configureExternalRouting(device: AudioDeviceInfo?, type: MicType) {
        if (type != MicType.BLUETOOTH || device == null) return
        if (!hasBluetoothConnectPermission()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val commDevices = audioManager.availableCommunicationDevices
                val matchingComm = commDevices.firstOrNull {
                    it.id == device.id ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                if (matchingComm != null) {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    communicationDeviceSet = audioManager.setCommunicationDevice(matchingComm)
                }
            } catch (_: Exception) {
            }
        } else {
            @Suppress("DEPRECATION")
            try {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                audioManager.startBluetoothSco()
                audioManager.isBluetoothScoOn = true
                bluetoothScoActive = true
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseRouting() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (communicationDeviceSet) {
                try {
                    audioManager.clearCommunicationDevice()
                } catch (_: Exception) {
                }
                communicationDeviceSet = false
                audioManager.mode = AudioManager.MODE_NORMAL
            }
        } else if (bluetoothScoActive) {
            @Suppress("DEPRECATION")
            try {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
            } catch (_: Exception) {
            }
            bluetoothScoActive = false
            audioManager.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun attachAudioEffects(sessionId: Int) {
        releaseAudioEffects()
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply {
                    enabled = noiseSuppressionEnabled
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (AutomaticGainControl.isAvailable()) {
                automaticGainControl = AutomaticGainControl.create(sessionId)?.apply {
                    enabled = agcEnabled
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun applyAudioEffectsLocked() {
        try {
            noiseSuppressor?.enabled = noiseSuppressionEnabled
        } catch (_: Exception) {
        }
        try {
            automaticGainControl?.enabled = agcEnabled
        } catch (_: Exception) {
        }
    }

    private fun releaseAudioEffects() {
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
        }
        noiseSuppressor = null
        try {
            automaticGainControl?.release()
        } catch (_: Exception) {
        }
        automaticGainControl = null
    }

    private fun joinAndRelease() {
        try {
            captureThread?.join(600)
        } catch (_: InterruptedException) {
        }
        captureThread = null
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
