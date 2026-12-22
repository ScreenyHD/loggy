package com.example.loggy.pipeline

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.pow

class LogGLRenderer(private val onSurfaceReady: (SurfaceTexture) -> Unit) : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    var requestRenderCallback: (() -> Unit)? = null
    var onHistogramBinsUpdated: ((List<Float>) -> Unit)? = null

    private var textureId: Int = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var updateSurface = false

    var videoEncoderCore: VideoEncoderCore? = null
    var isRecording = false
    private var eglEncoderSurface: javax.microedition.khronos.egl.EGLSurface? = null
    private var eglConfig: javax.microedition.khronos.egl.EGLConfig? = null
    private var viewWidth = 0
    private var viewHeight = 0

    // Dynamic record dimensions matching target resolution & aspect ratio
    var recordWidth = 1920
    var recordHeight = 1080
    var targetRecordFps = 30

    // Dynamic aspect ratio string ("16:9", "4:3", "2.35:1", "2:1", "2.66:1")
    var currentAspectRatio: String = "16:9"

    // GPU Color Temperature (2000K..10000K) and Tint (-30..+30)
    var isManualWb: Boolean = false
    var wbTemp: Float = 5500f
    var tint: Float = 0f
    var isFrontCamera: Boolean = false

    // Camera Stream dimensions (usually standard 16:9 or 4:3 to prevent ISP stretching)
    var streamWidth = 1920
    var streamHeight = 1080

    fun setStreamDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            streamWidth = width
            streamHeight = height
            surfaceTexture?.setDefaultBufferSize(width, height)
        }
    }

    fun setRecordDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            recordWidth = width
            recordHeight = height
        }
    }

    private val histogramBuffer: ByteBuffer = ByteBuffer.allocateDirect(32 * 32 * 4).order(ByteOrder.nativeOrder())
    private val rCounts = IntArray(32)
    private val gCounts = IntArray(32)
    private val bCounts = IntArray(32)
    private val rRaw = FloatArray(32)
    private val gRaw = FloatArray(32)
    private val bRaw = FloatArray(32)
    private var frameCounter = 0

    private val vertexShaderCode = """
        #version 300 es
        in vec4 vPosition;
        in vec4 vTexCoord;
        uniform mat4 uSTMatrix;
        uniform mat4 uMVPMatrix;
        out vec2 texCoord;
        void main() {
            gl_Position = uMVPMatrix * vPosition;
            texCoord = (uSTMatrix * vTexCoord).xy;
        }
    """.trimIndent()

    private val fragmentShaderCode = """
        #version 300 es
        #extension GL_OES_EGL_image_external_essl3 : require
        precision mediump float;
        
        in vec2 texCoord;
        uniform samplerExternalOES sTexture;
        uniform int uLogProfile; // 0=Rec.709, 1=S-Log3, 2=LOG-C, 3=V-Log
        uniform int uIs10Bit;     // 0=8-bit SDR, 1=10-bit HLG10 HDR stream
        uniform vec3 uWbTintGain; // (rGain, gGain, bGain) applied in linear space
        uniform int uFocusPeaking;
        uniform int uIsPreview;
        uniform vec2 uTexelSize;
        
        out vec4 outColor;

        vec3 linearizeHLG(vec3 v) {
            vec3 result = vec3(0.0);
            for (int i=0; i<3; i++) {
                float x = v[i];
                if (x <= 0.5) {
                    result[i] = (x * x) / 3.0;
                } else {
                    result[i] = (exp((x - 0.55991073) / 0.17883277) + 0.28466892) / 12.0;
                }
            }
            return clamp(result, 0.0, 1.0);
        }

        // Official ITU-R BT.2100 HLG Forward OETF
        vec3 encodeHLG(vec3 linear) {
            vec3 result = vec3(0.0);
            for (int i = 0; i < 3; i++) {
                float x = linear[i];
                if (x <= (1.0 / 12.0)) {
                    result[i] = sqrt(3.0 * max(x, 0.0));
                } else {
                    result[i] = 0.17883277 * log(max(12.0 * x - 0.28466892, 0.0001)) + 0.55991073;
                }
            }
            return clamp(result, 0.0, 1.0);
        }

        // Official Pure Sony S-Log3 Curve
        vec3 applySLog3(vec3 x) {
            vec3 result = vec3(0.0);
            for(int i=0; i<3; i++) {
                if (x[i] >= 0.01125) {
                    result[i] = (420.0 + (log(x[i] + 0.01) / 2.3025851 - log(0.19) / 2.3025851) * 261.5) / 1023.0;
                } else {
                    result[i] = (x[i] * 6774.237 + 95.0) / 1023.0;
                }
            }
            return clamp(result, 0.0, 1.0);
        }

        // Official Pure ARRI Alexa LogC Curve
        vec3 applyLogC(vec3 x) {
            vec3 result = vec3(0.0);
            for(int i=0; i<3; i++) {
                if (x[i] > 0.010591) {
                    result[i] = 0.247190 * (log(5.555556 * x[i] + 0.052272) / 2.3025851) + 0.385537;
                } else {
                    result[i] = 5.367655 * x[i] + 0.092809;
                }
            }
            return clamp(result, 0.0, 1.0);
        }

        // Official Pure Panasonic V-Log Curve
        vec3 applyVLog(vec3 x) {
            vec3 result = vec3(0.0);
            for(int i=0; i<3; i++) {
                if (x[i] < 0.0181) {
                    result[i] = 5.6 * x[i] + 0.125;
                } else {
                    result[i] = 0.241514 * (log(x[i] + 0.00873) / 2.3025851) + 0.598219;
                }
            }
            return clamp(result, 0.0, 1.0);
        }
        
        float luma(vec3 color) {
            return dot(color, vec3(0.299, 0.587, 0.114));
        }
        
        void main() {
            vec4 color = texture(sTexture, texCoord);
            vec3 outRgb = color.rgb;
            
            if (uIs10Bit == 1) {
                // 10-bit HLG10 HDR stream from ISP
                if (uLogProfile == 0 && uWbTintGain.r == 1.0 && uWbTintGain.g == 1.0 && uWbTintGain.b == 1.0) {
                    // Direct zero-overhead hardware pass-through for native Rec.2020
                    outRgb = color.rgb;
                } else {
                    vec3 linearRGB = linearizeHLG(outRgb) * uWbTintGain;
                    linearRGB = clamp(linearRGB, 0.0, 1.0);
                    
                    if (uLogProfile == 1) { // S-Log3
                        outRgb = applySLog3(linearRGB);
                    } else if (uLogProfile == 2) { // LOG-C
                        outRgb = applyLogC(linearRGB);
                    } else if (uLogProfile == 3) { // V-Log
                        outRgb = applyVLog(linearRGB);
                    } else {
                        outRgb = encodeHLG(linearRGB);
                    }
                }
            } else {
                // 8-bit SDR stream from ISP
                if (uLogProfile == 0 && uWbTintGain.r == 1.0 && uWbTintGain.g == 1.0 && uWbTintGain.b == 1.0) {
                    // Direct zero-overhead hardware pass-through for native Rec.709
                    outRgb = color.rgb;
                } else {
                    vec3 linearRGB = pow(outRgb, vec3(1.8)) * uWbTintGain;
                    linearRGB = clamp(linearRGB, 0.0, 1.0);
                    
                    if (uLogProfile == 1) { // S-Log3
                        outRgb = applySLog3(linearRGB);
                    } else if (uLogProfile == 2) { // LOG-C
                        outRgb = applyLogC(linearRGB);
                    } else if (uLogProfile == 3) { // V-Log
                        outRgb = applyVLog(linearRGB);
                    } else {
                        outRgb = pow(linearRGB, vec3(1.0 / 1.8));
                    }
                }
            }
            
            if (uIsPreview == 1 && uFocusPeaking == 1) {
                float dx = uTexelSize.x;
                float dy = uTexelSize.y;
                
                float c00 = luma(texture(sTexture, texCoord + vec2(-dx, -dy)).rgb);
                float c10 = luma(texture(sTexture, texCoord + vec2(0.0, -dy)).rgb);
                float c20 = luma(texture(sTexture, texCoord + vec2(dx, -dy)).rgb);
                
                float c01 = luma(texture(sTexture, texCoord + vec2(-dx, 0.0)).rgb);
                float c21 = luma(texture(sTexture, texCoord + vec2(dx, 0.0)).rgb);
                
                float c02 = luma(texture(sTexture, texCoord + vec2(-dx, dy)).rgb);
                float c12 = luma(texture(sTexture, texCoord + vec2(0.0, dy)).rgb);
                float c22 = luma(texture(sTexture, texCoord + vec2(dx, dy)).rgb);
                
                float sx = (c20 + 2.0 * c21 + c22) - (c00 + 2.0 * c01 + c02);
                float sy = (c02 + 2.0 * c12 + c22) - (c00 + 2.0 * c10 + c20);
                
                float edge = sqrt(sx * sx + sy * sy);
                
                // Calibrated edge threshold with noise suppression & smooth green edge overlay
                float peakFactor = smoothstep(0.35, 0.65, edge);
                if (peakFactor > 0.05) {
                    outRgb = mix(outRgb, vec3(0.0, 1.0, 0.2), peakFactor * 0.85);
                }
            }
            
            outColor = vec4(outRgb, color.a);
        }
    """.trimIndent()

    private var shaderProgram: Int = 0
    private var positionHandle: Int = 0
    private var texCoordHandle: Int = 0
    private var stMatrixHandle: Int = 0
    private var mvpMatrixHandle: Int = 0
    private var logProfileHandle: Int = 0
    private var is10BitHandle: Int = 0
    private var wbTintGainHandle: Int = 0
    
    private var focusPeakingHandle: Int = 0
    private var isPreviewHandle: Int = 0
    private var texelSizeHandle: Int = 0
    
    var isFocusPeakingEnabled = false
    var is10BitMode: Boolean = true

    private val stMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    
    private val quadCoords = floatArrayOf(
        -1.0f, -1.0f, 0.0f,
         1.0f, -1.0f, 0.0f,
        -1.0f,  1.0f, 0.0f,
         1.0f,  1.0f, 0.0f
    )
    
    private val texCoords = floatArrayOf(
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    )

    private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(quadCoords.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(quadCoords)
        position(0)
    }

    private val texBuffer: FloatBuffer = ByteBuffer.allocateDirect(texCoords.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(texCoords)
        position(0)
    }
        
    var currentLogProfile: Int = 2 // LOG-C default

    @Volatile
    var stopRecordingPending = false

    private var recordingStartPtsNs: Long = -1L
    private var lastVideoPtsNs: Long = -1L
    private var recordedFrameCount: Long = 0L

    fun setRecording(recording: Boolean, encoder: VideoEncoderCore?) {
        if (recording) {
            videoEncoderCore = encoder
            recordingStartPtsNs = -1L
            lastVideoPtsNs = -1L
            recordedFrameCount = 0L
            isRecording = true
        } else {
            isRecording = false
            stopRecordingPending = true
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        eglConfig = config
        textureId = createOESTexture()
        surfaceTexture = SurfaceTexture(textureId).apply {
            setOnFrameAvailableListener(this@LogGLRenderer)
        }

        val vertexShader = loadShader(GLES30.GL_VERTEX_SHADER, vertexShaderCode)
        val fragmentShader = loadShader(GLES30.GL_FRAGMENT_SHADER, fragmentShaderCode)

        shaderProgram = GLES30.glCreateProgram().also {
            GLES30.glAttachShader(it, vertexShader)
            GLES30.glAttachShader(it, fragmentShader)
            GLES30.glLinkProgram(it)

            val linkStatus = IntArray(1)
            GLES30.glGetProgramiv(it, GLES30.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                val error = GLES30.glGetProgramInfoLog(it)
                GLES30.glDeleteProgram(it)
                throw RuntimeException("Error linking GL program: $error")
            }
        }

        positionHandle = GLES30.glGetAttribLocation(shaderProgram, "vPosition")
        texCoordHandle = GLES30.glGetAttribLocation(shaderProgram, "vTexCoord")
        stMatrixHandle = GLES30.glGetUniformLocation(shaderProgram, "uSTMatrix")
        mvpMatrixHandle = GLES30.glGetUniformLocation(shaderProgram, "uMVPMatrix")
        logProfileHandle = GLES30.glGetUniformLocation(shaderProgram, "uLogProfile")
        is10BitHandle = GLES30.glGetUniformLocation(shaderProgram, "uIs10Bit")
        wbTintGainHandle = GLES30.glGetUniformLocation(shaderProgram, "uWbTintGain")
        focusPeakingHandle = GLES30.glGetUniformLocation(shaderProgram, "uFocusPeaking")
        isPreviewHandle = GLES30.glGetUniformLocation(shaderProgram, "uIsPreview")
        texelSizeHandle = GLES30.glGetUniformLocation(shaderProgram, "uTexelSize")

        onSurfaceReady(surfaceTexture!!)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        var hasNewCameraFrame = false
        synchronized(this) {
            if (updateSurface) {
                try {
                    surfaceTexture?.updateTexImage()
                    surfaceTexture?.getTransformMatrix(stMatrix)

                    Matrix.translateM(stMatrix, 0, 0.5f, 0.5f, 0f)
                    val rotAngle = -90f
                    Matrix.rotateM(stMatrix, 0, rotAngle, 0f, 0f, 1f)
                    Matrix.translateM(stMatrix, 0, -0.5f, -0.5f, 0f)
                    hasNewCameraFrame = true
                } catch (e: Exception) {
                    Log.w("LogGLRenderer", "Failed to updateTexImage during surface transition", e)
                }

                updateSurface = false
            }
        }

        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        drawQuad(isPreview = true)

        frameCounter++
        if (frameCounter % 6 == 0 && onHistogramBinsUpdated != null) {
            computeRealHistogram()
        }

        val encoder = videoEncoderCore
        if (isRecording && encoder != null && hasNewCameraFrame) {
            val egl = javax.microedition.khronos.egl.EGLContext.getEGL() as javax.microedition.khronos.egl.EGL10
            val display = egl.eglGetCurrentDisplay()
            val context = egl.eglGetCurrentContext()
            val drawSurface = egl.eglGetCurrentSurface(javax.microedition.khronos.egl.EGL10.EGL_DRAW)
            val readSurface = egl.eglGetCurrentSurface(javax.microedition.khronos.egl.EGL10.EGL_READ)

            if (eglEncoderSurface == null && eglConfig != null) {
                val attribs = intArrayOf(javax.microedition.khronos.egl.EGL10.EGL_NONE)
                eglEncoderSurface = egl.eglCreateWindowSurface(display, eglConfig, encoder.inputSurface, attribs)
            }

            if (eglEncoderSurface != null && eglEncoderSurface != javax.microedition.khronos.egl.EGL10.EGL_NO_SURFACE) {
                egl.eglMakeCurrent(display, eglEncoderSurface, eglEncoderSurface, context)
                GLES30.glViewport(0, 0, recordWidth, recordHeight)
                drawQuad(isPreview = false)
                
                try {
                    val egl14Display = android.opengl.EGL14.eglGetCurrentDisplay()
                    val egl14Surface = android.opengl.EGL14.eglGetCurrentSurface(android.opengl.EGL14.EGL_DRAW)
                    val rawTimestampNs = surfaceTexture?.timestamp ?: 0L
                    val frameTimestampNs = if (rawTimestampNs > 0) rawTimestampNs else System.nanoTime()

                    val targetFps = targetRecordFps.coerceIn(15, 120)
                    val idealIntervalNs = 1_000_000_000L / targetFps

                    if (recordingStartPtsNs < 0L) {
                        recordingStartPtsNs = frameTimestampNs
                        lastVideoPtsNs = 0L
                        recordedFrameCount = 1L
                        android.opengl.EGLExt.eglPresentationTimeANDROID(egl14Display, egl14Surface, 0L)
                    } else {
                        val elapsedHardwareNs = (frameTimestampNs - recordingStartPtsNs).coerceAtLeast(0L)
                        val expectedFrameIndex = ((elapsedHardwareNs + idealIntervalNs / 2) / idealIntervalNs).coerceAtLeast(recordedFrameCount)
                        var normalizedPtsNs = expectedFrameIndex * idealIntervalNs
                        if (normalizedPtsNs <= lastVideoPtsNs) {
                            normalizedPtsNs = lastVideoPtsNs + idealIntervalNs
                        }
                        lastVideoPtsNs = normalizedPtsNs
                        recordedFrameCount = expectedFrameIndex + 1L
                        android.opengl.EGLExt.eglPresentationTimeANDROID(egl14Display, egl14Surface, normalizedPtsNs)
                    }

                    egl.eglSwapBuffers(display, eglEncoderSurface)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                egl.eglMakeCurrent(display, drawSurface, readSurface, context)
            }
            
            try {
                encoder.drainEncoder(false)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        
        if (stopRecordingPending) {
            stopRecordingPending = false
            if (eglEncoderSurface != null) {
                val egl = javax.microedition.khronos.egl.EGLContext.getEGL() as javax.microedition.khronos.egl.EGL10
                val display = egl.eglGetCurrentDisplay()
                egl.eglDestroySurface(display, eglEncoderSurface)
                eglEncoderSurface = null
            }
            videoEncoderCore = null
        }
    }

    private fun computeRealHistogram() {
        val callback = onHistogramBinsUpdated ?: return
        if (viewWidth <= 32 || viewHeight <= 32) return

        histogramBuffer.rewind()
        val startX = maxOf(0, (viewWidth - 32) / 2)
        val startY = maxOf(0, (viewHeight - 32) / 2)
        GLES30.glReadPixels(startX, startY, 32, 32, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, histogramBuffer)

        java.util.Arrays.fill(rCounts, 0)
        java.util.Arrays.fill(gCounts, 0)
        java.util.Arrays.fill(bCounts, 0)

        histogramBuffer.rewind()
        var totalPixels = 0
        while (histogramBuffer.hasRemaining() && totalPixels < 1024) {
            val r = histogramBuffer.get().toInt() and 0xFF
            val g = histogramBuffer.get().toInt() and 0xFF
            val b = histogramBuffer.get().toInt() and 0xFF
            histogramBuffer.get() // skip alpha

            val rBin = (r * 31.99f / 255f).toInt().coerceIn(0, 31)
            val gBin = (g * 31.99f / 255f).toInt().coerceIn(0, 31)
            val bBin = (b * 31.99f / 255f).toInt().coerceIn(0, 31)

            rCounts[rBin]++
            gCounts[gBin]++
            bCounts[bBin]++
            totalPixels++
        }

        var maxCount = 1
        for (i in 0 until 32) {
            if (rCounts[i] > maxCount) maxCount = rCounts[i]
            if (gCounts[i] > maxCount) maxCount = gCounts[i]
            if (bCounts[i] > maxCount) maxCount = bCounts[i]
        }
        val maxF = maxCount.toFloat()

        // Normalize with slight power scaling to preserve midtone/shadow balance
        for (i in 0 until 32) {
            rRaw[i] = (rCounts[i] / maxF).toDouble().pow(0.8).toFloat()
            gRaw[i] = (gCounts[i] / maxF).toDouble().pow(0.8).toFloat()
            bRaw[i] = (bCounts[i] / maxF).toDouble().pow(0.8).toFloat()
        }

        // Apply 3-point Gaussian smoothing [0.20, 0.60, 0.20] so curves are smooth organic waves
        val result = ArrayList<Float>(96)
        for (i in 0 until 32) {
            val prev = if (i > 0) rRaw[i - 1] else rRaw[i]
            val curr = rRaw[i]
            val next = if (i < 31) rRaw[i + 1] else rRaw[i]
            result.add((prev * 0.20f + curr * 0.60f + next * 0.20f).coerceIn(0.02f, 1.0f))
        }
        for (i in 0 until 32) {
            val prev = if (i > 0) gRaw[i - 1] else gRaw[i]
            val curr = gRaw[i]
            val next = if (i < 31) gRaw[i + 1] else gRaw[i]
            result.add((prev * 0.20f + curr * 0.60f + next * 0.20f).coerceIn(0.02f, 1.0f))
        }
        for (i in 0 until 32) {
            val prev = if (i > 0) bRaw[i - 1] else bRaw[i]
            val curr = bRaw[i]
            val next = if (i < 31) bRaw[i + 1] else bRaw[i]
            result.add((prev * 0.20f + curr * 0.60f + next * 0.20f).coerceIn(0.02f, 1.0f))
        }

        callback(result)
    }

    private fun drawQuad(isPreview: Boolean) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(shaderProgram)
        
        val texAspect = streamWidth.toFloat() / streamHeight.toFloat()
        val targetWidth = if (isPreview) viewWidth else recordWidth
        val targetHeight = if (isPreview) viewHeight else recordHeight
        
        if (targetWidth > 0 && targetHeight > 0 && streamWidth > 0 && streamHeight > 0) {
            val targetAspect = targetWidth.toFloat() / targetHeight.toFloat()
            Matrix.setIdentityM(mvpMatrix, 0)
            if (targetAspect > texAspect) {
                // Viewport is wider than texture. Scale Y to crop top and bottom.
                Matrix.scaleM(mvpMatrix, 0, 1.0f, targetAspect / texAspect, 1.0f)
            } else {
                // Viewport is taller than texture. Scale X to crop left and right.
                Matrix.scaleM(mvpMatrix, 0, texAspect / targetAspect, 1.0f, 1.0f)
            }
        } else {
            Matrix.setIdentityM(mvpMatrix, 0)
        }
        
        GLES30.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
        
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        GLES30.glEnableVertexAttribArray(positionHandle)
        GLES30.glVertexAttribPointer(positionHandle, 3, GLES30.GL_FLOAT, false, 0, vertexBuffer)

        GLES30.glEnableVertexAttribArray(texCoordHandle)
        GLES30.glVertexAttribPointer(texCoordHandle, 2, GLES30.GL_FLOAT, false, 0, texBuffer)
        
        GLES30.glUniformMatrix4fv(stMatrixHandle, 1, false, stMatrix, 0)
        GLES30.glUniform1i(logProfileHandle, currentLogProfile)
        GLES30.glUniform1i(is10BitHandle, if (is10BitMode) 1 else 0)

        val wbGain = if (isManualWb) {
            val t = wbTemp.coerceIn(2000f, 10000f)
            // Correlated Color Temperature (Kelvin):
            // < 5600K -> cool blue shift (neutralize warm tungsten)
            // > 5600K -> warm golden amber shift (neutralize cool shade)
            var r = java.lang.Math.pow((t / 5600.0), 0.65).toFloat()
            var g = 1.0f
            var b = java.lang.Math.pow((5600.0 / t), 0.75).toFloat()

            // Tint Component (Green <-> Magenta / Pink):
            // tint in [-30 .. +30]
            val delta = (tint / 30.0f).coerceIn(-1.0f, 1.0f)
            if (delta < 0.0f) {
                // Towards Magenta / Pink: Attenuate Green, Boost Red and Blue
                val mag = -delta
                g *= (1.0f - 0.40f * mag)
                r *= (1.0f + 0.30f * mag)
                b *= (1.0f + 0.30f * mag)
            } else if (delta > 0.0f) {
                // Towards Green: Boost Green, Attenuate Red and Blue
                g *= (1.0f + 0.45f * delta)
                r *= (1.0f - 0.18f * delta)
                b *= (1.0f - 0.18f * delta)
            }
            floatArrayOf(r, g, b)
        } else {
            floatArrayOf(1.0f, 1.0f, 1.0f)
        }
        GLES30.glUniform3f(wbTintGainHandle, wbGain[0], wbGain[1], wbGain[2])
        
        GLES30.glUniform1i(focusPeakingHandle, if (isFocusPeakingEnabled) 1 else 0)
        GLES30.glUniform1i(isPreviewHandle, if (isPreview) 1 else 0)
        GLES30.glUniform2f(texelSizeHandle, 1.0f / streamWidth.toFloat(), 1.0f / streamHeight.toFloat())

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        
        GLES30.glDisableVertexAttribArray(positionHandle)
        GLES30.glDisableVertexAttribArray(texCoordHandle)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        synchronized(this) {
            updateSurface = true
        }
        requestRenderCallback?.invoke()
    }

    private fun createOESTexture(): Int {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textures[0])
        GLES30.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST.toFloat())
        GLES30.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR.toFloat())
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return textures[0]
    }

    private fun loadShader(type: Int, shaderCode: String): Int {
        return GLES30.glCreateShader(type).also { shader ->
            GLES30.glShaderSource(shader, shaderCode)
            GLES30.glCompileShader(shader)
        }
    }
}
