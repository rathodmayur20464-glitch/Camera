package com.cinepro.cam.recorder

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface
import com.cinepro.cam.audio.AudioCapturePipeline
import com.cinepro.cam.model.VideoQualityConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware-accelerated H.264 + AAC 48kHz 192kbps cinema video recorder.
 * Receives processed OpenGL ES 3.0 frames via [videoInputSurface] and external-mic PCM frames
 * via [feedAudioPcm], muxing both into MP4 saved directly to MediaStore (`Movies/CineProCam`).
 */
class CinemaVideoRecorder(
    private val context: Context
) {
    companion object {
        private const val VIDEO_MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val AUDIO_MIME = MediaFormat.MIMETYPE_AUDIO_AAC
        private const val AUDIO_BITRATE = 192_000
        private const val IFRAME_INTERVAL_SEC = 1
    }

    private val isRecording = AtomicBoolean(false)
    private val muxerLock = Any()

    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null

    private var videoInputSurface: Surface? = null
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var legacyOutputFile: File? = null

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false

    private var baseTimestampUs = -1L
    private var lastVideoPtsUs = 0L
    private var lastAudioPtsUs = 0L

    private val videoBufferInfo = MediaCodec.BufferInfo()
    private val audioBufferInfo = MediaCodec.BufferInfo()

    fun start(quality: VideoQualityConfig): Surface {
        check(!isRecording.get()) { "Recorder is already active" }

        baseTimestampUs = -1L
        lastVideoPtsUs = 0L
        lastAudioPtsUs = 0L
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false

        val displayName = "CinePro_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
        mediaMuxer = createMuxer(displayName)

        // Configure H.264 Video Encoder
        val videoFormat = MediaFormat.createVideoFormat(VIDEO_MIME, quality.width, quality.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, quality.bitrateMbps * 1_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, quality.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, IFRAME_INTERVAL_SEC)
        }
        val vCodec = MediaCodec.createEncoderByType(VIDEO_MIME)
        vCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = vCodec.createInputSurface()
        vCodec.start()

        // Configure AAC 48kHz 192kbps Audio Encoder
        val audioFormat = MediaFormat.createAudioFormat(
            AUDIO_MIME,
            AudioCapturePipeline.SAMPLE_RATE_HZ,
            AudioCapturePipeline.CHANNEL_COUNT
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val aCodec = MediaCodec.createEncoderByType(AUDIO_MIME)
        aCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        aCodec.start()

        videoEncoder = vCodec
        audioEncoder = aCodec
        videoInputSurface = inputSurface
        isRecording.set(true)
        return inputSurface
    }

    /**
     * Called from the GL thread immediately after swapping the encoder EGLSurface.
     */
    fun drainVideoEncoder(endOfStream: Boolean = false) {
        if (!isRecording.get() && !endOfStream) return
        val codec = videoEncoder ?: return
        synchronized(muxerLock) {
            if (endOfStream) {
                try {
                    codec.signalEndOfInputStream()
                } catch (_: Exception) {
                }
            }
            drainCodecLocked(codec, videoBufferInfo, isVideo = true, endOfStream = endOfStream)
        }
    }

    /**
     * Called from the AudioCapturePipeline thread with processed 48kHz 16-bit PCM bytes.
     */
    fun feedAudioPcm(pcmData: ByteArray, length: Int, rawTimestampUs: Long) {
        if (!isRecording.get()) return
        val codec = audioEncoder ?: return

        synchronized(muxerLock) {
            if (!isRecording.get()) return
            try {
                val inputIndex = codec.dequeueInputBuffer(5_000)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex) ?: return
                    inputBuffer.clear()
                    val copyLen = length.coerceAtMost(inputBuffer.capacity())
                    inputBuffer.put(pcmData, 0, copyLen)
                    val ptsUs = normalizeTimestampUs(rawTimestampUs, isVideo = false)
                    codec.queueInputBuffer(inputIndex, 0, copyLen, ptsUs, 0)
                }
                drainCodecLocked(codec, audioBufferInfo, isVideo = false, endOfStream = false)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Finalizes both codecs and the MP4 container, returning the saved MediaStore [Uri].
     */
    fun stop(): Uri? {
        if (!isRecording.getAndSet(false)) return null

        synchronized(muxerLock) {
            try {
                videoEncoder?.let {
                    it.signalEndOfInputStream()
                    drainCodecLocked(it, videoBufferInfo, isVideo = true, endOfStream = true)
                }
            } catch (_: Exception) {
            }

            try {
                audioEncoder?.let { codec ->
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        codec.queueInputBuffer(idx, 0, 0, lastAudioPtsUs + 20_000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                    drainCodecLocked(codec, audioBufferInfo, isVideo = false, endOfStream = true)
                }
            } catch (_: Exception) {
            }

            try {
                videoEncoder?.stop()
                videoEncoder?.release()
            } catch (_: Exception) {
            }
            videoEncoder = null

            try {
                audioEncoder?.stop()
                audioEncoder?.release()
            } catch (_: Exception) {
            }
            audioEncoder = null

            try {
                videoInputSurface?.release()
            } catch (_: Exception) {
            }
            videoInputSurface = null

            val hadValidData = muxerStarted
            try {
                if (muxerStarted) {
                    mediaMuxer?.stop()
                }
                mediaMuxer?.release()
            } catch (_: Exception) {
            }
            mediaMuxer = null
            muxerStarted = false

            try {
                outputPfd?.close()
            } catch (_: Exception) {
            }
            outputPfd = null

            val savedUri = finalizeMediaStoreEntry(hadValidData)
            outputUri = null
            legacyOutputFile = null
            return savedUri
        }
    }

    private fun drainCodecLocked(
        codec: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        isVideo: Boolean,
        endOfStream: Boolean
    ) {
        val timeoutUs = if (endOfStream) 10_000L else 0L
        var eosAttempts = 0
        while (true) {
            val outIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosAttempts > 20) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val muxer = mediaMuxer ?: break
                    if (muxerStarted) break
                    val newFormat = codec.outputFormat
                    if (isVideo) {
                        videoTrackIndex = muxer.addTrack(newFormat)
                    } else {
                        audioTrackIndex = muxer.addTrack(newFormat)
                    }
                    if (videoTrackIndex >= 0 && audioTrackIndex >= 0) {
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outIndex)
                    if (encodedData != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        muxerStarted
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        val trackIdx = if (isVideo) videoTrackIndex else audioTrackIndex
                        if (isVideo) {
                            bufferInfo.presentationTimeUs = normalizeTimestampUs(
                                bufferInfo.presentationTimeUs,
                                isVideo = true
                            )
                        }
                        if (trackIdx >= 0) {
                            mediaMuxer?.writeSampleData(trackIdx, encodedData, bufferInfo)
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun normalizeTimestampUs(rawUs: Long, isVideo: Boolean): Long {
        if (baseTimestampUs < 0L) {
            baseTimestampUs = rawUs
        }
        var rel = (rawUs - baseTimestampUs).coerceAtLeast(0L)
        if (isVideo) {
            if (rel <= lastVideoPtsUs && lastVideoPtsUs > 0L) {
                rel = lastVideoPtsUs + 1_000L
            }
            lastVideoPtsUs = rel
        } else {
            if (rel <= lastAudioPtsUs && lastAudioPtsUs > 0L) {
                rel = lastAudioPtsUs + 1_000L
            }
            lastAudioPtsUs = rel
        }
        return rel
    }

    private fun createMuxer(displayName: String): MediaMuxer {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CineProCam")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Unable to create MediaStore video entry")
            val pfd = resolver.openFileDescriptor(uri, "w")
                ?: throw IllegalStateException("Unable to open FileDescriptor for $uri")
            outputUri = uri
            outputPfd = pfd
            MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } else {
            @Suppress("DEPRECATION")
            val moviesDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "CineProCam"
            )
            if (!moviesDir.exists()) moviesDir.mkdirs()
            val file = File(moviesDir, displayName)
            legacyOutputFile = file
            outputUri = Uri.fromFile(file)
            MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        }
    }

    private fun finalizeMediaStoreEntry(hadValidData: Boolean): Uri? {
        val uri = outputUri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri != null) {
            val resolver = context.contentResolver
            if (hadValidData) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, values, null, null)
                return uri
            } else {
                resolver.delete(uri, null, null)
                return null
            }
        } else {
            val file = legacyOutputFile
            if (file != null && hadValidData && file.exists() && file.length() > 0) {
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("video/mp4"), null)
                return Uri.fromFile(file)
            } else {
                file?.delete()
                return null
            }
        }
    }
}
