package com.cinepro.cam.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.cinepro.cam.R
import com.cinepro.cam.ml.SegmentationMaskFrame
import com.cinepro.cam.model.BgStudioState
import com.cinepro.cam.model.ColorGradeState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Dedicated OpenGL ES 3.0 + EGL14 rendering pipeline.
 * Renders the live Camera2 OES stream through the CinePro grading & AI background-spotlight shader
 * to both the on-screen display surface (with optional Zebra stripes) and the H.264 MediaCodec
 * encoder surface (clean, zebra-free, with exact presentation timestamps).
 */
class CinemaGlRenderer(
    private val context: Context,
    private val onCameraSurfaceTextureReady: (SurfaceTexture) -> Unit,
    private val onEncoderFrameRendered: () -> Unit
) {
    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
    }

    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var displaySurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var encoderSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId: Int = 0
    private var cameraTexId: Int = 0
    private var maskTexId: Int = 0
    private var cameraSurfaceTexture: SurfaceTexture? = null

    private var displayWidth: Int = 1080
    private var displayHeight: Int = 1920
    private var encoderWidth: Int = 1080
    private var encoderHeight: Int = 1920

    private val texMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val startTimeNs = System.nanoTime()

    private val quadVertices: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(
            floatArrayOf(
                -1f, -1f,
                1f, -1f,
                -1f, 1f,
                1f, 1f
            )
        ).apply { position(0) }

    private val quadTexCoords: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(
            floatArrayOf(
                0f, 0f,
                1f, 0f,
                0f, 1f,
                1f, 1f
            )
        ).apply { position(0) }

    // Uniform locations
    private var uTexMatrixLoc = -1
    private var uMvpMatrixLoc = -1
    private var uCameraTexLoc = -1
    private var uMaskTexLoc = -1
    private var uTexelSizeLoc = -1
    private var uAspectRatioLoc = -1
    private var uTimeLoc = -1
    private var uHighlightsLoc = -1
    private var uShadowsLoc = -1
    private var uContrastLoc = -1
    private var uSaturationLoc = -1
    private var uSharpnessLoc = -1
    private var uLookPresetLoc = -1
    private var uSegmentationEnabledLoc = -1
    private var uMirrorMaskLoc = -1
    private var uRimIntensityLoc = -1
    private var uSpot1EnabledLoc = -1
    private var uSpot1PosLoc = -1
    private var uSpot1ColorLoc = -1
    private var uSpot1RadiusLoc = -1
    private var uSpot1IntensityLoc = -1
    private var uSpot2EnabledLoc = -1
    private var uSpot2PosLoc = -1
    private var uSpot2ColorLoc = -1
    private var uSpot2RadiusLoc = -1
    private var uSpot2IntensityLoc = -1
    private var uZebraEnabledLoc = -1

    @Volatile
    private var colorGrade: ColorGradeState = ColorGradeState()

    @Volatile
    private var bgStudio: BgStudioState = BgStudioState()

    @Volatile
    private var zebraEnabled: Boolean = false

    @Volatile
    private var isFrontFacing: Boolean = true

    @Volatile
    private var pendingMask: SegmentationMaskFrame? = null
    private var maskBuffer: ByteBuffer? = null
    private var uploadedMaskW = 0
    private var uploadedMaskH = 0

    @Volatile
    private var isReleased = false

    fun updateColorGrade(state: ColorGradeState) {
        colorGrade = state
    }

    fun updateBgStudio(state: BgStudioState) {
        bgStudio = state
    }

    fun updateZebraEnabled(enabled: Boolean) {
        zebraEnabled = enabled
    }

    fun updateCameraFacing(frontFacing: Boolean) {
        isFrontFacing = frontFacing
    }

    fun submitSegmentationMask(frame: SegmentationMaskFrame) {
        pendingMask = frame
    }

    fun start(outputSurface: Surface, width: Int, height: Int) {
        isReleased = false
        displayWidth = width.coerceAtLeast(1)
        displayHeight = height.coerceAtLeast(1)

        if (glThread == null) {
            glThread = HandlerThread("CinePro-GL3").apply { start() }
            glHandler = Handler(glThread!!.looper)
        }

        glHandler?.post {
            initEgl(outputSurface)
            initGlProgram()
            initTextures()
            Matrix.setIdentityM(mvpMatrix, 0)
            cameraSurfaceTexture?.let { onCameraSurfaceTextureReady(it) }
        }
    }

    fun resizeDisplay(width: Int, height: Int) {
        glHandler?.post {
            displayWidth = width.coerceAtLeast(1)
            displayHeight = height.coerceAtLeast(1)
        }
    }

    fun attachEncoderSurface(surface: Surface, width: Int, height: Int) {
        val latch = CountDownLatch(1)
        glHandler?.post {
            try {
                detachEncoderSurfaceInternal()
                val cfg = eglConfig
                if (cfg != null && eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    val attribs = intArrayOf(EGL14.EGL_NONE)
                    encoderSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, surface, attribs, 0)
                    encoderWidth = width.coerceAtLeast(1)
                    encoderHeight = height.coerceAtLeast(1)
                }
            } finally {
                latch.countDown()
            }
        }
        try {
            latch.await(500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
    }

    fun detachEncoderSurface() {
        val latch = CountDownLatch(1)
        glHandler?.post {
            try {
                detachEncoderSurfaceInternal()
            } finally {
                latch.countDown()
            }
        }
        try {
            latch.await(500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
    }

    fun release() {
        isReleased = true
        val latch = CountDownLatch(1)
        val handler = glHandler
        if (handler != null) {
            handler.post {
                try {
                    releaseInternal()
                } finally {
                    latch.countDown()
                }
            }
            try {
                latch.await(800, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
            }
        }
        glThread?.quitSafely()
        try {
            glThread?.join(500)
        } catch (_: InterruptedException) {
        }
        glThread = null
        glHandler = null
    }

    private fun initEgl(outputSurface: Surface) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )

        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0)
        eglConfig = configs[0] ?: throw IllegalStateException("No matching EGL3 config found")

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        displaySurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, outputSurface, surfaceAttribs, 0)
        EGL14.eglMakeCurrent(eglDisplay, displaySurface, displaySurface, eglContext)
    }

    private fun initGlProgram() {
        val vertexSrc = readRawShader(R.raw.cinema_vertex)
        val fragmentSrc = readRawShader(R.raw.cinema_fragment)

        val vertexShader = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc)
        val fragmentShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)

        programId = GLES30.glCreateProgram()
        GLES30.glAttachShader(programId, vertexShader)
        GLES30.glAttachShader(programId, fragmentShader)
        GLES30.glLinkProgram(programId)

        GLES30.glDeleteShader(vertexShader)
        GLES30.glDeleteShader(fragmentShader)

        uTexMatrixLoc = GLES30.glGetUniformLocation(programId, "uTexMatrix")
        uMvpMatrixLoc = GLES30.glGetUniformLocation(programId, "uMvpMatrix")
        uCameraTexLoc = GLES30.glGetUniformLocation(programId, "uCameraTex")
        uMaskTexLoc = GLES30.glGetUniformLocation(programId, "uMaskTex")
        uTexelSizeLoc = GLES30.glGetUniformLocation(programId, "uTexelSize")
        uAspectRatioLoc = GLES30.glGetUniformLocation(programId, "uAspectRatio")
        uTimeLoc = GLES30.glGetUniformLocation(programId, "uTime")
        uHighlightsLoc = GLES30.glGetUniformLocation(programId, "uHighlights")
        uShadowsLoc = GLES30.glGetUniformLocation(programId, "uShadows")
        uContrastLoc = GLES30.glGetUniformLocation(programId, "uContrast")
        uSaturationLoc = GLES30.glGetUniformLocation(programId, "uSaturation")
        uSharpnessLoc = GLES30.glGetUniformLocation(programId, "uSharpness")
        uLookPresetLoc = GLES30.glGetUniformLocation(programId, "uLookPreset")
        uSegmentationEnabledLoc = GLES30.glGetUniformLocation(programId, "uSegmentationEnabled")
        uMirrorMaskLoc = GLES30.glGetUniformLocation(programId, "uMirrorMask")
        uRimIntensityLoc = GLES30.glGetUniformLocation(programId, "uRimIntensity")
        uSpot1EnabledLoc = GLES30.glGetUniformLocation(programId, "uSpot1Enabled")
        uSpot1PosLoc = GLES30.glGetUniformLocation(programId, "uSpot1Pos")
        uSpot1ColorLoc = GLES30.glGetUniformLocation(programId, "uSpot1Color")
        uSpot1RadiusLoc = GLES30.glGetUniformLocation(programId, "uSpot1Radius")
        uSpot1IntensityLoc = GLES30.glGetUniformLocation(programId, "uSpot1Intensity")
        uSpot2EnabledLoc = GLES30.glGetUniformLocation(programId, "uSpot2Enabled")
        uSpot2PosLoc = GLES30.glGetUniformLocation(programId, "uSpot2Pos")
        uSpot2ColorLoc = GLES30.glGetUniformLocation(programId, "uSpot2Color")
        uSpot2RadiusLoc = GLES30.glGetUniformLocation(programId, "uSpot2Radius")
        uSpot2IntensityLoc = GLES30.glGetUniformLocation(programId, "uSpot2Intensity")
        uZebraEnabledLoc = GLES30.glGetUniformLocation(programId, "uZebraEnabled")
    }

    private fun initTextures() {
        val textures = IntArray(2)
        GLES30.glGenTextures(2, textures, 0)
        cameraTexId = textures[0]
        maskTexId = textures[1]

        // External OES texture for Camera2 SurfaceTexture
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        // 2D R8 texture for ML Kit Selfie Segmentation Mask
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val defaultPixel = ByteBuffer.allocateDirect(1).put(0.toByte()).apply { position(0) }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, 1, 1, 0,
            GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, defaultPixel
        )
        uploadedMaskW = 1
        uploadedMaskH = 1

        cameraSurfaceTexture = SurfaceTexture(cameraTexId).apply {
            setOnFrameAvailableListener({ onFrameAvailable() }, glHandler)
        }
    }

    private fun onFrameAvailable() {
        if (isReleased || eglDisplay == EGL14.EGL_NO_DISPLAY || displaySurface == EGL14.EGL_NO_SURFACE) return
        val st = cameraSurfaceTexture ?: return

        EGL14.eglMakeCurrent(eglDisplay, displaySurface, displaySurface, eglContext)
        try {
            st.updateTexImage()
        } catch (_: Exception) {
            return
        }
        st.getTransformMatrix(texMatrix)
        uploadPendingMaskIfNeeded()

        val frameTimeNs = System.nanoTime()

        // 1. Render to on-screen display surface (with optional Zebra stripes)
        drawQuad(displayWidth, displayHeight, allowZebra = true, nowNs = frameTimeNs)
        EGL14.eglSwapBuffers(eglDisplay, displaySurface)

        // 2. Render clean frame to MediaCodec video encoder surface if recording
        if (encoderSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, encoderSurface, encoderSurface, eglContext)
            drawQuad(encoderWidth, encoderHeight, allowZebra = false, nowNs = frameTimeNs)
            EGLExt.eglPresentationTimeANDROID(eglDisplay, encoderSurface, frameTimeNs)
            EGL14.eglSwapBuffers(eglDisplay, encoderSurface)
            onEncoderFrameRendered()
            EGL14.eglMakeCurrent(eglDisplay, displaySurface, displaySurface, eglContext)
        }
    }

    private fun uploadPendingMaskIfNeeded() {
        val frame = pendingMask ?: return
        pendingMask = null

        var buf = maskBuffer
        if (buf == null || buf.capacity() < frame.maskBytes.size) {
            buf = ByteBuffer.allocateDirect(frame.maskBytes.size)
            maskBuffer = buf
        }
        buf.clear()
        buf.put(frame.maskBytes)
        buf.position(0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)

        if (uploadedMaskW != frame.width || uploadedMaskH != frame.height) {
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, frame.width, frame.height, 0,
                GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf
            )
            uploadedMaskW = frame.width
            uploadedMaskH = frame.height
        } else {
            GLES30.glTexSubImage2D(
                GLES30.GL_TEXTURE_2D, 0, 0, 0, frame.width, frame.height,
                GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf
            )
        }
    }

    private fun drawQuad(viewportW: Int, viewportH: Int, allowZebra: Boolean, nowNs: Long) {
        GLES30.glViewport(0, 0, viewportW, viewportH)
        GLES30.glClearColor(0.03f, 0.04f, 0.06f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        GLES30.glUseProgram(programId)

        GLES30.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES30.glUniform1i(uCameraTexLoc, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
        GLES30.glUniform1i(uMaskTexLoc, 1)

        GLES30.glUniform2f(uTexelSizeLoc, 1f / viewportW.toFloat(), 1f / viewportH.toFloat())
        GLES30.glUniform1f(uAspectRatioLoc, viewportW.toFloat() / viewportH.toFloat())
        GLES30.glUniform1f(uTimeLoc, ((nowNs - startTimeNs) / 1_000_000_000.0).toFloat())

        val grade = colorGrade
        GLES30.glUniform1f(uHighlightsLoc, grade.highlightsRecovery)
        GLES30.glUniform1f(uShadowsLoc, grade.shadowsLift)
        GLES30.glUniform1f(uContrastLoc, grade.contrast)
        GLES30.glUniform1f(uSaturationLoc, grade.saturation)
        GLES30.glUniform1f(uSharpnessLoc, grade.sharpness)
        GLES30.glUniform1i(uLookPresetLoc, grade.look.presetIndex)

        val bg = bgStudio
        GLES30.glUniform1i(uSegmentationEnabledLoc, if (bg.segmentationEnabled) 1 else 0)
        GLES30.glUniform1i(uMirrorMaskLoc, if (isFrontFacing) 1 else 0)
        GLES30.glUniform1f(uRimIntensityLoc, bg.rimLightIntensity)

        GLES30.glUniform1i(uSpot1EnabledLoc, if (bg.spot1.enabled) 1 else 0)
        GLES30.glUniform2f(uSpot1PosLoc, bg.spot1.x, bg.spot1.y)
        GLES30.glUniform3f(uSpot1ColorLoc, bg.spot1.color.red, bg.spot1.color.green, bg.spot1.color.blue)
        GLES30.glUniform1f(uSpot1RadiusLoc, bg.spot1.radius)
        GLES30.glUniform1f(uSpot1IntensityLoc, bg.spot1.intensity)

        GLES30.glUniform1i(uSpot2EnabledLoc, if (bg.spot2.enabled) 1 else 0)
        GLES30.glUniform2f(uSpot2PosLoc, bg.spot2.x, bg.spot2.y)
        GLES30.glUniform3f(uSpot2ColorLoc, bg.spot2.color.red, bg.spot2.color.green, bg.spot2.color.blue)
        GLES30.glUniform1f(uSpot2RadiusLoc, bg.spot2.radius)
        GLES30.glUniform1f(uSpot2IntensityLoc, bg.spot2.intensity)

        GLES30.glUniform1i(uZebraEnabledLoc, if (allowZebra && zebraEnabled) 1 else 0)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, quadVertices)

        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 0, quadTexCoords)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    private fun detachEncoderSurfaceInternal() {
        if (encoderSurface != EGL14.EGL_NO_SURFACE && eglDisplay != EGL14.EGL_NO_DISPLAY) {
            if (displaySurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, displaySurface, displaySurface, eglContext)
            }
            EGL14.eglDestroySurface(eglDisplay, encoderSurface)
            encoderSurface = EGL14.EGL_NO_SURFACE
        }
    }

    private fun releaseInternal() {
        detachEncoderSurfaceInternal()
        cameraSurfaceTexture?.setOnFrameAvailableListener(null)
        cameraSurfaceTexture?.release()
        cameraSurfaceTexture = null

        if (programId != 0) {
            GLES30.glDeleteProgram(programId)
            programId = 0
        }
        val texIds = intArrayOf(cameraTexId, maskTexId)
        GLES30.glDeleteTextures(2, texIds, 0)
        cameraTexId = 0
        maskTexId = 0

        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (displaySurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, displaySurface)
                displaySurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw RuntimeException("GLSL compile error ($type): $log")
        }
        return shader
    }

    private fun readRawShader(resId: Int): String {
        return context.resources.openRawResource(resId).bufferedReader().use { it.readText() }
    }
}
