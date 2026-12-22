package com.example.loggy.ui.components

import android.content.ContentValues
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.loggy.pipeline.AudioEncoderCore
import com.example.loggy.pipeline.AudioPreviewMonitor
import com.example.loggy.pipeline.LogGLRenderer
import com.example.loggy.pipeline.MuxerWrapper
import com.example.loggy.pipeline.VideoEncoderCore
import com.example.loggy.theme.CinePrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

fun calculateEncodeDimensions(resolution: String, aspectRatio: String): Pair<Int, Int> {
    val (baseW, baseH) = when (resolution) {
        "2K" -> Pair(2560, 1440)
        "4K" -> Pair(3840, 2160)
        "8K" -> Pair(7680, 4320)
        else -> Pair(1920, 1080) // 1080p
    }

    return when (aspectRatio) {
        "4:3" -> Pair((baseH * (4f / 3f)).toInt(), baseH) // 4:3 Sensor (e.g. 2880x2160 for 4K)
        "2.35:1" -> Pair(baseW, ((baseW / 2.35f) / 2).toInt() * 2) // Cinemascope (e.g. 3840x1634)
        "2:1" -> Pair(baseW, baseW / 2) // Univisium (e.g. 3840x1920)
        "2.66:1" -> Pair(baseW, ((baseW / 2.66f) / 2).toInt() * 2)
        else -> Pair(baseW, baseH) // 16:9
    }
}

fun calculateStreamDimensions(resolution: String, aspectRatio: String): Pair<Int, Int> {
    val (baseW, baseH) = when (resolution) {
        "2K" -> Pair(2560, 1440)
        "4K" -> Pair(3840, 2160)
        "8K" -> Pair(7680, 4320)
        else -> Pair(1920, 1080) // 1080p
    }

    return if (aspectRatio == "4:3") {
        when (resolution) {
            "2K" -> Pair(1920, 1440)
            "4K" -> Pair(4000, 3000)
            "8K" -> Pair(7680, 5760)
            else -> Pair(1440, 1080)
        }
    } else {
        Pair(baseW, baseH)
    }
}

@Composable
fun CameraPreviewSurface(
    onSurfaceReady: (SurfaceTexture) -> Unit,
    logProfile: Int,
    isManualWb: Boolean = false,
    wbTemp: Float = 5500f,
    tint: Float = 0f,
    resolution: String = "4K",
    aspectRatio: String = "16:9",
    codec: String = "H.265",
    fps: Int = 30,
    isRecording: Boolean = false,
    hasAudioPermission: Boolean = false,
    bitrateBps: Int = 100_000_000,
    isStereo: Boolean = true,
    sampleRateHz: Int = 48000,
    audioSourceInt: Int = android.media.MediaRecorder.AudioSource.CAMCORDER,
    bitDepth: String = "10-bit",
    is10BitCapable: Boolean = true,
    isFrontCamera: Boolean = false,
    detectedFaces: List<RectF> = emptyList(),
    isFaceAfEnabled: Boolean = false,
    onAudioLevelsUpdated: (Float, Float) -> Unit = { _, _ -> },
    onHistogramBinsUpdated: (List<Float>) -> Unit = {},
    onTapToFocus: (xNorm: Float, yNorm: Float, width: Int, height: Int) -> Unit = { _, _, _, _ -> },
    onZoomPinch: (zoomFactorDelta: Float) -> Unit = {},
    onRecordingCompleted: () -> Unit = {},
    isFocusPeakingEnabled: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val encoder = remember { mutableStateOf<VideoEncoderCore?>(null) }
    val audioEncoder = remember { mutableStateOf<AudioEncoderCore?>(null) }
    val pfdState = remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    val activeVideoUri = remember { mutableStateOf<Uri?>(null) }
    val previewMonitor = remember { mutableStateOf<AudioPreviewMonitor?>(null) }

    val renderer = remember { 
        LogGLRenderer(onSurfaceReady = onSurfaceReady)
    }
    
    renderer.currentLogProfile = logProfile
    renderer.is10BitMode = (bitDepth == "10-bit") && is10BitCapable
    renderer.targetRecordFps = fps
    renderer.currentAspectRatio = aspectRatio
    renderer.isFrontCamera = isFrontCamera
    renderer.isManualWb = isManualWb
    renderer.wbTemp = wbTemp
    renderer.tint = tint
    renderer.onHistogramBinsUpdated = onHistogramBinsUpdated
    renderer.isFocusPeakingEnabled = isFocusPeakingEnabled

    var tapPoint by remember { mutableStateOf<Offset?>(null) }
    val focusRingScale = remember { Animatable(1.4f) }
    val focusRingAlpha = remember { Animatable(1.0f) }
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(isRecording, isStereo, sampleRateHz, audioSourceInt, hasAudioPermission) {
        if (!isRecording && hasAudioPermission) {
            val monitor = AudioPreviewMonitor(isStereo = isStereo, sampleRate = sampleRateHz, audioSourceInt = audioSourceInt)
            monitor.onAudioLevelsUpdated = onAudioLevelsUpdated
            monitor.start()
            previewMonitor.value = monitor
        } else {
            previewMonitor.value?.stop()
            previewMonitor.value = null
        }
        onDispose {
            previewMonitor.value?.stop()
            previewMonitor.value = null
        }
    }

    val (encodeWidth, encodeHeight) = remember(resolution, aspectRatio) {
        calculateEncodeDimensions(resolution, aspectRatio)
    }
    val (streamWidth, streamHeight) = remember(resolution, aspectRatio) {
        calculateStreamDimensions(resolution, aspectRatio)
    }

    LaunchedEffect(encodeWidth, encodeHeight, streamWidth, streamHeight) {
        renderer.setRecordDimensions(encodeWidth, encodeHeight)
        renderer.setStreamDimensions(streamWidth, streamHeight)
    }

    LaunchedEffect(isRecording, bitrateBps, isStereo, sampleRateHz, codec, audioSourceInt, encodeWidth, encodeHeight, fps) {
        if (isRecording) {
            renderer.setRecordDimensions(encodeWidth, encodeHeight)

            val contentValues = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "Loggy_video_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Loggy")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
            if (uri != null) {
                activeVideoUri.value = uri
                val pfd = resolver.openFileDescriptor(uri, "w")
                if (pfd != null) {
                    pfdState.value = pfd
                    val muxerWrapper = MuxerWrapper(pfd.fileDescriptor, 2)
            
                    val newEncoder = VideoEncoderCore(
                        width = encodeWidth,
                        height = encodeHeight,
                        bitRate = bitrateBps,
                        muxerWrapper = muxerWrapper,
                        codecType = codec,
                        bitDepth = bitDepth,
                        fps = fps
                    )
                    val newAudioEncoder = AudioEncoderCore(
                        muxerWrapper = muxerWrapper,
                        audioSource = audioSourceInt,
                        sampleRate = sampleRateHz,
                        bitRate = 320_000,
                        isStereo = isStereo
                    )
                    newAudioEncoder.onAudioLevelsUpdated = onAudioLevelsUpdated
                    
                    encoder.value = newEncoder
                    audioEncoder.value = newAudioEncoder
                    
                    renderer.setRecording(true, newEncoder)
                    newAudioEncoder.start()
                }
            }
        } else {
            renderer.setRecording(false, null)
            val oldAudioEncoder = audioEncoder.value
            val oldEncoder = encoder.value
            val oldPfd = pfdState.value
            val recordedUri = activeVideoUri.value
            
            audioEncoder.value = null
            encoder.value = null
            pfdState.value = null
            activeVideoUri.value = null
            
            if (oldEncoder != null || oldAudioEncoder != null) {
                coroutineScope.launch(Dispatchers.IO) {
                    try {
                        oldAudioEncoder?.release()
                    } catch (e: Exception) {
                        Log.e("CameraPreviewSurface", "Error releasing audio encoder", e)
                    }
                    try {
                        oldEncoder?.release()
                    } catch (e: Exception) {
                        Log.e("CameraPreviewSurface", "Error releasing video encoder", e)
                    }
                    try {
                        oldPfd?.close()
                    } catch (e: Exception) {
                        Log.e("CameraPreviewSurface", "Error closing PFD", e)
                    }
                    if (recordedUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        try {
                            val values = ContentValues().apply {
                                put(MediaStore.Video.Media.IS_PENDING, 0)
                            }
                            context.contentResolver.update(recordedUri, values, null, null)
                        } catch (e: Exception) {
                            Log.e("CameraPreviewSurface", "Error clearing IS_PENDING on recorded file", e)
                        }
                    }
                    onRecordingCompleted()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioEncoder.value?.release()
            encoder.value?.release()
            pfdState.value?.close()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var isPinching = false
                    var wasMoved = false
                    val downPos = down.position
                    val downTime = System.currentTimeMillis()

                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) {
                            isPinching = true
                            val zoomChange = event.calculateZoom()
                            if (zoomChange != 1.0f) {
                                onZoomPinch(zoomChange)
                                event.changes.forEach { it.consume() }
                            }
                        } else if (!isPinching) {
                            val change = event.changes.first()
                            val dist = (change.position - downPos).getDistance()
                            if (dist > 20f) {
                                wasMoved = true
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (!isPinching && !wasMoved && (System.currentTimeMillis() - downTime) < 500) {
                        val xNorm = (downPos.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val yNorm = (downPos.y / size.height.toFloat()).coerceIn(0f, 1f)
                        onTapToFocus(xNorm, yNorm, size.width, size.height)

                        tapPoint = downPos
                        coroutineScope.launch {
                            focusRingScale.snapTo(1.5f)
                            focusRingAlpha.snapTo(1.0f)
                            focusRingScale.animateTo(1.0f, tween(250))
                            focusRingAlpha.animateTo(0.0f, tween(1200))
                            tapPoint = null
                        }
                    }
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                    renderer.requestRenderCallback = { this.requestRender() }
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                }
            },
            update = { view ->
                view.requestRender()
            }
        )

        // Render animated Tap-to-Focus ring indicator
        if (tapPoint != null && focusRingAlpha.value > 0f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = tapPoint!!
                val ringRadius = 36f * focusRingScale.value
                val color = CinePrimary.copy(alpha = focusRingAlpha.value)

                drawCircle(color = color, radius = ringRadius, center = p, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5f))
                drawLine(color = color, start = Offset(p.x - ringRadius - 6f, p.y), end = Offset(p.x - ringRadius + 6f, p.y), strokeWidth = 2f)
                drawLine(color = color, start = Offset(p.x + ringRadius - 6f, p.y), end = Offset(p.x + ringRadius + 6f, p.y), strokeWidth = 2f)
                drawLine(color = color, start = Offset(p.x, p.y - ringRadius - 6f), end = Offset(p.x, p.y - ringRadius + 6f), strokeWidth = 2f)
                drawLine(color = color, start = Offset(p.x, p.y + ringRadius - 6f), end = Offset(p.x, p.y + ringRadius + 6f), strokeWidth = 2f)
            }
        }

        // Render Live Face Detection Tracking Boxes (Cinema Corner Brackets)
        if (isFaceAfEnabled && detectedFaces.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val canvasW = size.width
                val canvasH = size.height
                val bracketColor = Color(0xFFE5A93C) // Cinema Gold / Amber

                for (face in detectedFaces) {
                    val rawLeft = face.left * canvasW
                    val rawRight = face.right * canvasW
                    val left = if (isFrontCamera) (canvasW - rawRight) else rawLeft
                    val right = if (isFrontCamera) (canvasW - rawLeft) else rawRight
                    val top = face.top * canvasH
                    val bottom = face.bottom * canvasH

                    val boxW = right - left
                    val boxH = bottom - top
                    if (boxW > 10f && boxH > 10f) {
                        val bracketLen = (minOf(boxW, boxH) * 0.25f).coerceIn(8f, 28f)
                        val strokeW = 2.5f

                        // Top-Left Corner
                        drawLine(bracketColor, Offset(left, top), Offset(left + bracketLen, top), strokeWidth = strokeW)
                        drawLine(bracketColor, Offset(left, top), Offset(left, top + bracketLen), strokeWidth = strokeW)

                        // Top-Right Corner
                        drawLine(bracketColor, Offset(right, top), Offset(right - bracketLen, top), strokeWidth = strokeW)
                        drawLine(bracketColor, Offset(right, top), Offset(right, top + bracketLen), strokeWidth = strokeW)

                        // Bottom-Left Corner
                        drawLine(bracketColor, Offset(left, bottom), Offset(left + bracketLen, bottom), strokeWidth = strokeW)
                        drawLine(bracketColor, Offset(left, bottom), Offset(left, bottom - bracketLen), strokeWidth = strokeW)

                        // Bottom-Right Corner
                        drawLine(bracketColor, Offset(right, bottom), Offset(right - bracketLen, bottom), strokeWidth = strokeW)
                        drawLine(bracketColor, Offset(right, bottom), Offset(right, bottom - bracketLen), strokeWidth = strokeW)

                        // Center Focus Crosshair / Dot
                        val centerX = left + boxW / 2f
                        val centerY = top + boxH / 2f
                        drawCircle(bracketColor.copy(alpha = 0.85f), radius = 2.5f, center = Offset(centerX, centerY))
                    }
                }
            }
        }
    }
}
