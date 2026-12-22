package com.example.loggy.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.camera2.*
import android.hardware.camera2.params.MeteringRectangle
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import android.view.Surface
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

data class CameraLens(
    val id: String,
    val logicalId: String,
    val physicalId: String?,
    val name: String,
    val focalLength: Float,
    val facing: Int
)

data class CameraCapabilities(
    val isoRange: android.util.Range<Int>?,
    val exposureTimeRange: android.util.Range<Long>?,
    val minFocusDistance: Float?,
    val exposureCompensationRange: android.util.Range<Int>?,
    val exposureCompensationStep: Float,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float,
    val availableFpsRanges: List<android.util.Range<Int>>,
    val availableResolutions: List<android.util.Size>,
    val is10BitSupported: Boolean
)

class LoggyCameraManager(private val context: Context) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    
    private var targetBitDepth: String = "10-bit"

    fun setBitDepth(depth: String) {
        targetBitDepth = depth
    }

    fun startBackgroundThread() {
        backgroundThread = HandlerThread("CameraBackground").also { it.start() }
        backgroundHandler = Handler(backgroundThread!!.looper)
    }

    fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join()
            backgroundThread = null
            backgroundHandler = null
        } catch (e: InterruptedException) {
            Log.e("LoggyCameraManager", "Error stopping background thread", e)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun openCamera(cameraId: String): CameraDevice = suspendCoroutine { cont ->
        var resumed = false
        try {
            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    probe10BitFpsCapabilities(camera.id)
                    if (!resumed) {
                        resumed = true
                        cont.resume(camera)
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    cameraDevice?.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    cameraDevice?.close()
                    cameraDevice = null
                    if (!resumed) {
                        resumed = true
                        cont.resumeWithException(RuntimeException("Camera open error: $error"))
                    }
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            if (!resumed) {
                resumed = true
                cont.resumeWithException(e)
            }
        }
    }

    private fun createStandardCaptureSession(
        device: CameraDevice,
        targets: List<Surface>,
        physicalCameraId: String?,
        isLogical: Boolean,
        onSuccess: (CameraCaptureSession) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                val outputConfigs = targets.map { surface ->
                    val config = android.hardware.camera2.params.OutputConfiguration(surface)
                    if (physicalCameraId != null && isLogical) {
                        config.setPhysicalCameraId(physicalCameraId)
                    }
                    config
                }
                val executor = java.util.concurrent.Executor { command ->
                    backgroundHandler?.post(command) ?: command.run()
                }
                val sessionConfig = android.hardware.camera2.params.SessionConfiguration(
                    android.hardware.camera2.params.SessionConfiguration.SESSION_REGULAR,
                    outputConfigs,
                    executor,
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            captureSession = session
                            onSuccess(session)
                        }
                        override fun onConfigureFailed(session: CameraCaptureSession) = onError(RuntimeException("CameraCaptureSession configuration failed"))
                    }
                )
                device.createCaptureSession(sessionConfig)
            } else {
                device.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        onSuccess(session)
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) = onError(RuntimeException("CameraCaptureSession configuration failed"))
                }, backgroundHandler)
            }
        } catch (e: Exception) {
            onError(e)
        }
    }

    suspend fun createCaptureSession(targets: List<Surface>, physicalCameraId: String? = null): CameraCaptureSession = suspendCoroutine { cont ->
        var resumed = false
        val device = cameraDevice
        if (device == null) {
            cont.resumeWithException(RuntimeException("CameraDevice is null"))
            return@suspendCoroutine
        }

        try {
            val deviceChars = cameraManager.getCameraCharacteristics(device.id)
            val caps = deviceChars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            val is10BitCapability = caps?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) == true

            var use10Bit = false
            var selected10BitProfile = android.hardware.camera2.params.DynamicRangeProfiles.HLG10

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && is10BitCapability && targetBitDepth == "10-bit") {
                val profilesObj = deviceChars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                if (profilesObj != null) {
                    val supported = profilesObj.supportedProfiles
                    if (supported.contains(android.hardware.camera2.params.DynamicRangeProfiles.HLG10)) {
                        use10Bit = true
                        selected10BitProfile = android.hardware.camera2.params.DynamicRangeProfiles.HLG10
                    } else if (supported.contains(android.hardware.camera2.params.DynamicRangeProfiles.HDR10)) {
                        use10Bit = true
                        selected10BitProfile = android.hardware.camera2.params.DynamicRangeProfiles.HDR10
                    }
                }
            }

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && use10Bit) {
                val isLogical = caps?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true
                val outputConfigs = targets.map { surface ->
                    val config = android.hardware.camera2.params.OutputConfiguration(surface)
                    config.dynamicRangeProfile = selected10BitProfile
                    // Do NOT attach physicalCameraId during 10-bit HLG capture because camera HALs
                    // (e.g. Google Pixel Lyric HAL) do not support physical camera stream splitting concurrently with 10-bit HLG profiles.
                    config
                }
                
                val executor = java.util.concurrent.Executor { command ->
                    backgroundHandler?.post(command) ?: command.run()
                }
                val sessionConfig = android.hardware.camera2.params.SessionConfiguration(
                    android.hardware.camera2.params.SessionConfiguration.SESSION_REGULAR,
                    outputConfigs,
                    executor,
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            captureSession = session
                            isSession10Bit = true
                            if (!resumed) {
                                resumed = true
                                cont.resume(session)
                            }
                        }

                        override fun onConfigureFailed(session: CameraCaptureSession) {
                            Log.w("LoggyCameraManager", "10-bit SessionConfig failed, falling back to standard session")
                            isSession10Bit = false
                            if (!resumed) {
                                resumed = true
                                createStandardCaptureSession(device, targets, physicalCameraId, isLogical, { cont.resume(it) }, { cont.resumeWithException(it) })
                            }
                        }
                    }
                )
                device.createCaptureSession(sessionConfig)
            } else {
                val isLogical = caps?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true
                createStandardCaptureSession(device, targets, physicalCameraId, isLogical, {
                    isSession10Bit = false
                    if (!resumed) {
                        resumed = true
                        cont.resume(it)
                    }
                }, {
                    isSession10Bit = false
                    if (!resumed) {
                        resumed = true
                        cont.resumeWithException(it)
                    }
                })
            }
        } catch (e: Exception) {
            if (!resumed) {
                resumed = true
                cont.resumeWithException(e)
            }
        }
    }

    private var currentLogProfile: String = "LOG-C"
    private var stabilizationMode: String = "Off"
    private var targetAspectRatio: String = "16:9"
    private var lensCorrection: Boolean = false
    private var reduceNoise: Boolean = true
    private var increaseSharpening: Boolean = false

    private var manualIso: Int? = null
    private var manualExposureTimeNs: Long? = null
    private var manualWbTemp: Int? = null
    private var manualTint: Float? = null
    private var manualFocusDistance: Float? = null
    private var manualFps: Int? = null
    private var manualEv: Int? = null
    private var currentZoomRatio: Float = 1.0f
    private var isSession10Bit: Boolean = false

    private var cachedCharacteristics: CameraCharacteristics? = null
    private var cachedCharacteristicsCameraId: String? = null

    private fun getCachedCharacteristics(cameraId: String): CameraCharacteristics {
        if (cachedCharacteristicsCameraId == cameraId && cachedCharacteristics != null) {
            return cachedCharacteristics!!
        }
        val chars = cameraManager.getCameraCharacteristics(cameraId)
        cachedCharacteristics = chars
        cachedCharacteristicsCameraId = cameraId
        return chars
    }

    fun updateZoomForLens(lensName: String) {
        currentZoomRatio = if (lensName == "U-WIDE") 0.5f else 1.0f
    }
    
    private val _liveIso = kotlinx.coroutines.flow.MutableStateFlow<Int>(100)
    val liveIso = _liveIso.asStateFlow()
    
    private val _liveShutter = kotlinx.coroutines.flow.MutableStateFlow<Long>(10_000_000)
    val liveShutter = _liveShutter.asStateFlow()
    
    private val _liveFocusDistance = kotlinx.coroutines.flow.MutableStateFlow<Float>(0f)
    val liveFocusDistance = _liveFocusDistance.asStateFlow()
    
    private val _liveWbTemp = kotlinx.coroutines.flow.MutableStateFlow<Int>(5500)
    val liveWbTemp = _liveWbTemp.asStateFlow()

    private val _liveTint = kotlinx.coroutines.flow.MutableStateFlow<Float>(0f)
    val liveTint = _liveTint.asStateFlow()
    
    private val _detectedFaces = kotlinx.coroutines.flow.MutableStateFlow<List<RectF>>(emptyList())
    val detectedFaces: StateFlow<List<RectF>> = _detectedFaces.asStateFlow()

    var isFaceAfEnabled: Boolean = false
        set(value) {
            field = value
            if (!value) {
                _detectedFaces.value = emptyList()
                faceAfMeteringRect = null
            }
            previewSurface?.let { startPreview(it) }
        }

    private var tapFocusRect: MeteringRectangle? = null
    private var tapMeteringRect: MeteringRectangle? = null
    private var faceAfMeteringRect: MeteringRectangle? = null

    fun setAspectRatio(ratio: String) {
        targetAspectRatio = ratio
        if (captureSession != null) {
            previewSurface?.let { startPreview(it) }
        }
    }

    fun setLogProfile(profile: String) {
        currentLogProfile = profile
        if (captureSession != null) {
            previewSurface?.let { startPreview(it) }
        }
    }

    fun setStabilizationMode(mode: String) {
        stabilizationMode = mode
        if (captureSession != null) {
            previewSurface?.let { startPreview(it) }
        }
    }

    fun setEnhancements(lensCorr: Boolean, noiseRed: Boolean, sharpening: Boolean) {
        lensCorrection = lensCorr
        reduceNoise = noiseRed
        increaseSharpening = sharpening
        if (captureSession != null) {
            previewSurface?.let { startPreview(it) }
        }
    }

    fun setZoomRatio(ratio: Float) {
        currentZoomRatio = ratio.coerceAtLeast(0.5f)
        if (captureSession != null) {
            previewSurface?.let { startPreview(it) }
        }
    }

    fun updateManualControls(iso: Int?, exposureTimeNs: Long?, wbTemp: Int?, tint: Float?, focusDistance: Float?, fps: Int?, ev: Int?) {
        manualIso = iso
        val safeMaxExpNs = if (fps != null && fps > 0) 1_000_000_000L / fps else 1_000_000_000L
        manualExposureTimeNs = exposureTimeNs?.coerceAtMost(safeMaxExpNs)
        manualWbTemp = wbTemp
        manualTint = tint
        manualFocusDistance = focusDistance
        manualFps = fps
        manualEv = ev
        previewSurface?.let { startPreview(it) }
    }

    private var lastActiveCropRegion: Rect? = null

    fun triggerTapToFocus(xNorm: Float, yNorm: Float, viewW: Int, viewH: Int) {
        val device = cameraDevice ?: return
        val surface = previewSurface ?: return
        val chars = getCachedCharacteristics(device.id)
        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: Rect(0, 0, 1920, 1080)
        val crop = lastActiveCropRegion ?: activeArray

        val clampedX = xNorm.coerceIn(0f, 1f)
        val clampedY = yNorm.coerceIn(0f, 1f)
        val centerX = (crop.left + clampedX * crop.width()).toInt().coerceIn(crop.left, crop.right - 1)
        val centerY = (crop.top + clampedY * crop.height()).toInt().coerceIn(crop.top, crop.bottom - 1)

        val halfSize = (crop.width() * 0.08f).toInt()
        val rect = Rect(
            (centerX - halfSize).coerceAtLeast(crop.left),
            (centerY - halfSize).coerceAtLeast(crop.top),
            (centerX + halfSize).coerceAtMost(crop.right - 1),
            (centerY + halfSize).coerceAtMost(crop.bottom - 1)
        )

        val meterRect = MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX)
        tapFocusRect = meterRect
        tapMeteringRect = meterRect

        // Seamlessly update repeating preview request without single-shot capture or zoom jumps
        startPreview(surface, triggerFocus = false)
    }

    fun resetFocusToAuto() {
        tapFocusRect = null
        tapMeteringRect = null
        faceAfMeteringRect = null
        _detectedFaces.value = emptyList()
        previewSurface?.let { startPreview(it) }
    }

    private var previewSurface: Surface? = null

    private val previewUpdateRunnable = Runnable {
        executeStartPreview()
    }

    fun startPreview(surface: Surface, triggerFocus: Boolean = false) {
        this.previewSurface = surface
        val handler = backgroundHandler
        if (handler != null) {
            handler.removeCallbacks(previewUpdateRunnable)
            handler.post(previewUpdateRunnable)
        } else {
            executeStartPreview()
        }
    }

    private fun executeStartPreview() {
        try {
            val surface = previewSurface ?: return
            val device = cameraDevice ?: return
            val session = captureSession ?: return

            val captureRequestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            captureRequestBuilder.addTarget(surface)
            
            val chars = getCachedCharacteristics(device.id)

            // ── Stabilization (OIS / EIS) Explicit Off Protection ─────────
            when (stabilizationMode) {
                "Optic" -> {
                    val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                    if (oisModes != null && oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
                        captureRequestBuilder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
                        captureRequestBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                    }
                }
                "Standard" -> {
                    val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                    if (eisModes != null && eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)) {
                        captureRequestBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                        captureRequestBuilder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                    }
                }
                else -> { // Explicit OFF
                    captureRequestBuilder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                    captureRequestBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                }
            }

            // ── Zoom Ratio & Aspect Ratio Crop ───────────────────────────────────
            val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: Rect(0, 0, 1920, 1080)
            
            // Stream ratio matches what we configured in CameraPreviewSurface's calculateStreamDimensions.
            // All aspect ratios except 4:3 use a 16:9 stream buffer.
            val streamRatioFloat = if (targetAspectRatio == "4:3") {
                4f / 3f
            } else {
                16f / 9f
            }

            val sensorW = activeArray.width()
            val sensorH = activeArray.height()
            val sensorRatio = sensorW.toFloat() / sensorH.toFloat()

            var cropW = sensorW
            var cropH = sensorH

            // Crop the sensor strictly to the hardware stream aspect ratio to prevent the ISP from stretching.
            // Further aspect ratio cropping (e.g. to 2.66:1) happens natively in LogGLRenderer's MVP matrix.
            if (sensorRatio > streamRatioFloat) {
                cropW = (sensorH * streamRatioFloat).toInt()
            } else if (sensorRatio < streamRatioFloat) {
                cropH = (sensorW / streamRatioFloat).toInt()
            }

            cropW = cropW.coerceIn(1, sensorW)
            cropH = cropH.coerceIn(1, sensorH)

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) != null) {
                val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                val minZoom = zoomRange?.lower ?: 0.5f
                val maxZoom = (zoomRange?.upper ?: 10.0f).coerceAtLeast(1.0f)
                captureRequestBuilder.set(CaptureRequest.CONTROL_ZOOM_RATIO, currentZoomRatio.coerceIn(minZoom, maxZoom))
                lastActiveCropRegion = activeArray
                captureRequestBuilder.set(CaptureRequest.SCALER_CROP_REGION, activeArray)
            } else {
                val clampedZoom = currentZoomRatio.coerceAtLeast(1.0f)
                val zoomedCropW = (cropW / clampedZoom).toInt().coerceIn(1, sensorW)
                val zoomedCropH = (cropH / clampedZoom).toInt().coerceIn(1, sensorH)
                val cropL = (activeArray.left + (sensorW - zoomedCropW) / 2).coerceIn(activeArray.left, activeArray.right)
                val cropT = (activeArray.top + (sensorH - zoomedCropH) / 2).coerceIn(activeArray.top, activeArray.bottom)
                val cropRect = Rect(cropL, cropT, (cropL + zoomedCropW).coerceAtMost(activeArray.right), (cropT + zoomedCropH).coerceAtMost(activeArray.bottom))
                lastActiveCropRegion = cropRect
                captureRequestBuilder.set(CaptureRequest.SCALER_CROP_REGION, cropRect)
            }

            // ── Lens Correction & Noise Reduction & Edge Sharpening ─────────
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                val distortionModes = chars.get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)
                if (distortionModes != null) {
                    val targetDistortionMode = if (lensCorrection) {
                        if (distortionModes.contains(CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY)) {
                            CaptureRequest.DISTORTION_CORRECTION_MODE_HIGH_QUALITY
                        } else if (distortionModes.contains(CameraMetadata.DISTORTION_CORRECTION_MODE_FAST)) {
                            CaptureRequest.DISTORTION_CORRECTION_MODE_FAST
                        } else {
                            CaptureRequest.DISTORTION_CORRECTION_MODE_OFF
                        }
                    } else {
                        CaptureRequest.DISTORTION_CORRECTION_MODE_OFF
                    }
                    captureRequestBuilder.set(CaptureRequest.DISTORTION_CORRECTION_MODE, targetDistortionMode)
                }
            }

            val isFlatLog = currentLogProfile.equals("LOG-C", ignoreCase = true) ||
                            currentLogProfile.equals("S-LOG3", ignoreCase = true) ||
                            currentLogProfile.equals("V-LOG", ignoreCase = true)

            // Pure Cinema Rule: Hardware ISP Noise Reduction and Edge Sharpening are explicitly OFF in Log profiles 
            // to preserve untouched sensor dynamic range for post-production color grading.
            // For broadcast profiles, FAST mode is prioritized to prevent hardware ISP frame dropping during live 10-bit recording.
            val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
            val targetNrMode = if (isFlatLog) {
                CaptureRequest.NOISE_REDUCTION_MODE_OFF
            } else if (reduceNoise) {
                if (nrModes != null && nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_FAST)) {
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST
                } else if (nrModes != null && nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)) {
                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                } else {
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST
                }
            } else {
                if (nrModes != null && nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_OFF)) {
                    CaptureRequest.NOISE_REDUCTION_MODE_OFF
                } else if (nrModes != null && nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_FAST)) {
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST
                } else if (nrModes != null && nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)) {
                    CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL
                } else {
                    CaptureRequest.NOISE_REDUCTION_MODE_OFF
                }
            }
            captureRequestBuilder.set(CaptureRequest.NOISE_REDUCTION_MODE, targetNrMode)

            val edgeModes = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
            val targetEdgeMode = if (isFlatLog) {
                CaptureRequest.EDGE_MODE_OFF
            } else if (increaseSharpening) {
                if (edgeModes != null && edgeModes.contains(CameraMetadata.EDGE_MODE_FAST)) {
                    CaptureRequest.EDGE_MODE_FAST
                } else if (edgeModes != null && edgeModes.contains(CameraMetadata.EDGE_MODE_HIGH_QUALITY)) {
                    CaptureRequest.EDGE_MODE_HIGH_QUALITY
                } else {
                    CaptureRequest.EDGE_MODE_FAST
                }
            } else {
                if (edgeModes != null && edgeModes.contains(CameraMetadata.EDGE_MODE_OFF)) {
                    CaptureRequest.EDGE_MODE_OFF
                } else if (edgeModes != null && edgeModes.contains(CameraMetadata.EDGE_MODE_FAST)) {
                    CaptureRequest.EDGE_MODE_FAST
                } else {
                    CaptureRequest.EDGE_MODE_OFF
                }
            }
            captureRequestBuilder.set(CaptureRequest.EDGE_MODE, targetEdgeMode)

            // ── Manual vs Auto Exposure ────────────────────────────────────
            if (manualIso != null && manualExposureTimeNs != null) {
                captureRequestBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                captureRequestBuilder.set(CaptureRequest.SENSOR_SENSITIVITY, manualIso)
                
                // Constrain exposure time to the frame duration defined by the target FPS
                val maxAllowedExposureNs = if (manualFps != null && manualFps!! > 0) {
                    1_000_000_000L / manualFps!!
                } else {
                    1_000_000_000L
                }
                val safeExposureNs = manualExposureTimeNs!!.coerceAtMost(maxAllowedExposureNs)
                captureRequestBuilder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, safeExposureNs)
            } else {
                captureRequestBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
            
            // ── Focus & AF/AE Metering Regions ─────────────────────────────
            if (manualFocusDistance != null) {
                captureRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                captureRequestBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, manualFocusDistance)
            } else {
                captureRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                if (tapFocusRect != null) {
                    captureRequestBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(tapFocusRect!!))
                    captureRequestBuilder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(tapMeteringRect!!))
                } else if (isFaceAfEnabled && faceAfMeteringRect != null) {
                    captureRequestBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(faceAfMeteringRect!!))
                    captureRequestBuilder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(faceAfMeteringRect!!))
                }
                captureRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
            }
            
            // ── Target FPS Range ───────────────────────────────────────────
            if (manualFps != null) {
                val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                val is10BitOk = !isSession10Bit || is10BitFpsSupported(device?.id, manualFps!!)
                val target = if (is10BitOk) manualFps!! else manualFps!!.coerceAtMost(30)
                val bestRange = ranges?.find { it.upper == target && it.lower == target }
                    ?: ranges?.find { it.upper == target }
                    ?: ranges?.find { it.lower <= target && it.upper >= target }
                    ?: ranges?.find { it.upper == 30 && it.lower == 30 }
                    ?: ranges?.firstOrNull()
                if (bestRange != null) {
                    captureRequestBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestRange)
                }
            }

            // ── Exposure Compensation (EV) ─────────────────────────────────
            if (manualEv != null && (manualIso == null || manualExposureTimeNs == null)) {
                val compRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                if (compRange != null) {
                    val clampedEv = manualEv!!.coerceIn(compRange.lower, compRange.upper)
                    captureRequestBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
                }
            }

            // ── White Balance & Tint ───────────────────────────────────────
            if (manualWbTemp != null) {
                captureRequestBuilder.set(CaptureRequest.CONTROL_AWB_LOCK, true)
            } else {
                captureRequestBuilder.set(CaptureRequest.CONTROL_AWB_LOCK, false)
            }
            captureRequestBuilder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
            captureRequestBuilder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_FAST)

            // ── Tonemap Mode ───────────────────────────────────────────────
            // Always use TONEMAP_MODE_HIGH_QUALITY and let LogGLRenderer handle 
            // all Log profile curves on the GPU. Custom ISP contrast curves crash vendor HALs.
            val tonemapModes = chars.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)
            if (tonemapModes != null && tonemapModes.contains(CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)) {
                captureRequestBuilder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_HIGH_QUALITY)
            } else {
                captureRequestBuilder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_FAST)
            }

            var faceMode = CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF
            if (isFaceAfEnabled) {
                val availableFaceModes = chars.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
                if (availableFaceModes != null) {
                    if (availableFaceModes.contains(CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL)) {
                        faceMode = CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL
                    } else if (availableFaceModes.contains(CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE)) {
                        faceMode = CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE
                    }
                }
            }
            captureRequestBuilder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, faceMode)

            val captureCallback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                    val shutter = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                    val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE)
                    val wbGains = result.get(CaptureResult.COLOR_CORRECTION_GAINS)

                    if (iso != null) _liveIso.value = iso
                    if (shutter != null) _liveShutter.value = shutter
                    if (focus != null) _liveFocusDistance.value = focus
                    
                    if (wbGains != null) {
                        val r = wbGains.red
                        val g = (wbGains.greenEven + wbGains.greenOdd) / 2.0f
                        val b = wbGains.blue
                        if (r > 0f && b > 0f) {
                            val ratio = (r / b).toDouble()
                            // Calibrated mobile Bayer sensor CCT curve (D55 ref ratio ~1.4)
                            val estimatedKelvin = (4600.0 * java.lang.Math.pow(ratio, 0.58)).toInt().coerceIn(2000, 10000)
                            _liveWbTemp.value = estimatedKelvin

                            if (g > 0f) {
                                val gExpected = kotlin.math.sqrt(r * b) * 0.53f
                                val q = g / gExpected.coerceAtLeast(0.01f)
                                val estimatedTint = ((1.0f - q) * 45f).coerceIn(-30f, 30f)
                                _liveTint.value = estimatedTint
                            }
                        }
                    }

                    // Continuous Face AF Tracking & Preview Bounding Boxes
                    if (isFaceAfEnabled && manualFocusDistance == null) {
                        val faces = result.get(CaptureResult.STATISTICS_FACES)
                        val validFaces = faces?.filter { it.score >= 30 } ?: emptyList()

                        if (validFaces.isNotEmpty()) {
                            val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: Rect(0, 0, 1920, 1080)
                            val crop = lastActiveCropRegion ?: activeArray
                            val cropW = crop.width().toFloat().coerceAtLeast(1f)
                            val cropH = crop.height().toFloat().coerceAtLeast(1f)

                            val normalizedList = validFaces.map { face ->
                                val b = face.bounds
                                val leftNorm = ((b.left - crop.left).toFloat() / cropW).coerceIn(0f, 1f)
                                val topNorm = ((b.top - crop.top).toFloat() / cropH).coerceIn(0f, 1f)
                                val rightNorm = ((b.right - crop.left).toFloat() / cropW).coerceIn(0f, 1f)
                                val bottomNorm = ((b.bottom - crop.top).toFloat() / cropH).coerceIn(0f, 1f)
                                RectF(leftNorm, topNorm, rightNorm, bottomNorm)
                            }
                            _detectedFaces.value = normalizedList

                            // Steer continuous autofocus to the primary face if tap focus is not actively overriding
                            if (tapFocusRect == null) {
                                val primaryFace = validFaces.maxByOrNull { it.bounds.width() * it.bounds.height() }
                                if (primaryFace != null) {
                                    val faceBounds = primaryFace.bounds
                                    val currentFace = faceAfMeteringRect
                                    if (currentFace == null || 
                                        kotlin.math.abs(currentFace.rect.centerX() - faceBounds.centerX()) > 25 || 
                                        kotlin.math.abs(currentFace.rect.centerY() - faceBounds.centerY()) > 25 ||
                                        kotlin.math.abs(currentFace.rect.width() - faceBounds.width()) > 30) {
                                        
                                        faceAfMeteringRect = MeteringRectangle(faceBounds, MeteringRectangle.METERING_WEIGHT_MAX)
                                        previewSurface?.let { startPreview(it) }
                                    }
                                }
                            }
                        } else {
                            if (_detectedFaces.value.isNotEmpty()) {
                                _detectedFaces.value = emptyList()
                            }
                            if (faceAfMeteringRect != null && tapFocusRect == null) {
                                faceAfMeteringRect = null
                                previewSurface?.let { startPreview(it) }
                            }
                        }
                    } else {
                        if (_detectedFaces.value.isNotEmpty()) {
                            _detectedFaces.value = emptyList()
                        }
                        if (faceAfMeteringRect != null) {
                            faceAfMeteringRect = null
                        }
                    }
                }
            }

            if (device == cameraDevice && session == captureSession) {
                try {
                    session.setRepeatingRequest(captureRequestBuilder.build(), captureCallback, backgroundHandler)
                } catch (e: Exception) {
                    Log.w("LoggyCameraManager", "Repeating request failed with custom params, falling back to safe 30fps baseline", e)
                    try {
                        captureRequestBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, android.util.Range(30, 30))
                        captureRequestBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        session.setRepeatingRequest(captureRequestBuilder.build(), captureCallback, backgroundHandler)
                    } catch (e2: Exception) {
                        Log.e("LoggyCameraManager", "Safe fallback repeating request also failed", e2)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("LoggyCameraManager", "Error starting preview", e)
        }
    }

    fun closeCamera() {
        backgroundHandler?.removeCallbacks(previewUpdateRunnable)
        captureSession?.close()
        captureSession = null
        cameraDevice?.close()
        cameraDevice = null
        isSession10Bit = false
    }

    fun getActiveCameraCapabilities(cameraId: String?): CameraCapabilities? {
        if (cameraId == null) return null
        return try {
            val characteristics = getCachedCharacteristics(cameraId)
        
            val isoRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val exposureTimeRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val minFocusDistance = characteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
            val exposureCompRange = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val stepRational = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
            val stepFloat = stepRational?.toFloat() ?: 0.33333334f
            val zoomRange = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            } else null
            val minZoom = zoomRange?.lower ?: 1.0f
            val maxZoom = zoomRange?.upper ?: 10.0f
            val availableFpsRanges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
            
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(android.graphics.SurfaceTexture::class.java)?.toList() ?: emptyList()

            val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            val is10BitSupported = capabilities?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) ?: false

            CameraCapabilities(
                isoRange = isoRange,
                exposureTimeRange = exposureTimeRange,
                minFocusDistance = minFocusDistance,
                exposureCompensationRange = exposureCompRange,
                exposureCompensationStep = stepFloat,
                minZoomRatio = minZoom,
                maxZoomRatio = maxZoom,
                availableFpsRanges = availableFpsRanges.toList(),
                availableResolutions = sizes,
                is10BitSupported = is10BitSupported
            )
        } catch (e: Exception) {
            Log.e("LoggyCameraManager", "Error getting capabilities for $cameraId", e)
            null
        }
    }

    fun getSupportedResolutions(cameraId: String?): List<String> {
        val caps = getActiveCameraCapabilities(cameraId) ?: return listOf("1080p")
        val result = mutableListOf<String>()
        result.add("1080p")
        val sizes = caps.availableResolutions
        if (sizes.any { it.width >= 2560 || it.height >= 1440 }) {
            result.add("2K")
        }
        if (sizes.any { it.width >= 3840 || it.height >= 2160 }) {
            result.add("4K")
        }
        if (sizes.any { it.width >= 7680 || it.height >= 4320 }) {
            result.add("8K")
        }
        return result.distinct()
    }

    private val tenBitFpsSupportCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun is10BitFpsSupported(cameraId: String?, fps: Int): Boolean {
        if (cameraId == null) return false
        if (fps <= 30) return is10BitSupported(cameraId)
        val cacheKey = "$cameraId-$fps"
        tenBitFpsSupportCache[cacheKey]?.let { return it }

        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
            tenBitFpsSupportCache[cacheKey] = false
            return false
        }

        if (!is10BitSupported(cameraId)) {
            tenBitFpsSupportCache[cacheKey] = false
            return false
        }

        val device = cameraDevice
        if (device != null && device.id == cameraId) {
            try {
                val dummyTexture = android.graphics.SurfaceTexture(0).apply {
                    setDefaultBufferSize(1920, 1080)
                    detachFromGLContext()
                }
                val dummySurface = android.view.Surface(dummyTexture)
                val outputConfig = android.hardware.camera2.params.OutputConfiguration(dummySurface).apply {
                    dynamicRangeProfile = android.hardware.camera2.params.DynamicRangeProfiles.HLG10
                }
                val executor = java.util.concurrent.Executor { command ->
                    backgroundHandler?.post(command) ?: command.run()
                }
                val sessionConfig = android.hardware.camera2.params.SessionConfiguration(
                    android.hardware.camera2.params.SessionConfiguration.SESSION_REGULAR,
                    listOf(outputConfig),
                    executor,
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) { session.close() }
                        override fun onConfigureFailed(session: CameraCaptureSession) {}
                    }
                )

                val requestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                val chars = getCachedCharacteristics(cameraId)
                val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                val targetRange = ranges?.find { it.upper == fps && it.lower == fps } ?: ranges?.find { it.upper == fps }
                if (targetRange != null) {
                    requestBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, targetRange)
                }
                sessionConfig.sessionParameters = requestBuilder.build()

                val isSupported = device.isSessionConfigurationSupported(sessionConfig)
                dummySurface.release()
                dummyTexture.release()
                tenBitFpsSupportCache[cacheKey] = isSupported
                return isSupported
            } catch (e: Throwable) {
                Log.w("LoggyCameraManager", "isSessionConfigurationSupported check for $cameraId at $fps fps failed: ${e.message}")
                tenBitFpsSupportCache[cacheKey] = false
                return false
            }
        }

        return tenBitFpsSupportCache[cacheKey] ?: false
    }

    fun probe10BitFpsCapabilities(cameraId: String) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        if (!is10BitSupported(cameraId)) return
        val candidates = listOf(48, 50, 60, 90, 120)
        backgroundHandler?.post {
            for (fps in candidates) {
                is10BitFpsSupported(cameraId, fps)
            }
        }
    }

    fun getSupportedFpsList(cameraId: String?, bitDepth: String = "10-bit"): List<String> {
        val caps = getActiveCameraCapabilities(cameraId) ?: return listOf("24", "30", "60")
        val available = caps.availableFpsRanges
        if (available.isEmpty()) return listOf("24", "30", "60")

        val result = mutableListOf<String>()
        val candidates = listOf(24, 25, 30, 48, 50, 60, 90, 120)
        
        for (fps in candidates) {
            val matchesHardware = when (fps) {
                24 -> available.any { it.upper == 24 || (it.lower <= 24 && it.upper >= 30) }
                25 -> available.any { it.upper == 25 || (it.lower <= 25 && it.upper >= 30) }
                30 -> available.any { it.upper >= 30 }
                48 -> available.any { it.upper == 48 || it.lower == 48 }
                50 -> available.any { it.upper == 50 || it.lower == 50 }
                60 -> available.any { it.upper >= 60 }
                90 -> available.any { it.upper == 90 || it.lower == 90 }
                120 -> available.any { it.upper >= 120 }
                else -> false
            }
            if (!matchesHardware) continue

            if (bitDepth == "10-bit") {
                if (fps <= 30 || is10BitFpsSupported(cameraId, fps)) {
                    result.add(fps.toString())
                }
            } else {
                result.add(fps.toString())
            }
        }
        
        if (!result.contains("30")) result.add("30")
        return result.distinct().sortedBy { it.toIntOrNull() ?: 0 }
    }

    fun is10BitSupported(cameraId: String?): Boolean {
        if (cameraId == null) return false
        return try {
            val characteristics = getCachedCharacteristics(cameraId)
            val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            capabilities?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) ?: false
        } catch (e: Exception) {
            false
        }
    }

    fun findBestCameraId(): String? {
        for (cameraId in cameraManager.cameraIdList) {
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                val is10BitSupported = capabilities?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) ?: false
                if (is10BitSupported) {
                    Log.i("LoggyCameraManager", "Found 10-bit capable camera: $cameraId")
                    return cameraId
                }
            }
        }
        for (cameraId in cameraManager.cameraIdList) {
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            if (characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                return cameraId
            }
        }
        return null
    }

    fun getAvailableLenses(): List<CameraLens> {
        val lenses = mutableListOf<CameraLens>()
        val seenPhysicalIds = mutableSetOf<String>()

        fun processCameraId(logicalId: String, physId: String?, forceFacing: Int? = null) {
            val idToQuery = physId ?: logicalId
            try {
                val characteristics = cameraManager.getCameraCharacteristics(idToQuery)
                val facing = forceFacing ?: characteristics.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
                val focalLengths = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                
                if (focalLengths != null && focalLengths.isNotEmpty()) {
                    val focalLength = focalLengths[0]
                    var name = "UNKNOWN"
                    
                    if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                        name = "FRONT"
                    } else {
                        if (focalLength < 3.5f) {
                            name = "U-WIDE"
                        } else if (focalLength < 8.0f) {
                            name = "WIDE"
                        } else {
                            name = "TELE"
                        }
                    }
                    
                    if (!seenPhysicalIds.contains(idToQuery)) {
                        lenses.add(CameraLens(idToQuery, logicalId, physId, name, focalLength, facing))
                        seenPhysicalIds.add(idToQuery)
                    }
                }
            } catch (e: Exception) {
                Log.e("LoggyCameraManager", "Error querying camera $idToQuery", e)
            }
        }

        for (logicalId in cameraManager.cameraIdList) {
            try {
                val characteristics = cameraManager.getCameraCharacteristics(logicalId)
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
                val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                val isLogical = capabilities?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) ?: false
                
                if (isLogical) {
                    val physicalIds = characteristics.physicalCameraIds
                    for (physId in physicalIds) {
                        processCameraId(logicalId, physId, facing)
                    }
                } else {
                    processCameraId(logicalId, null, facing)
                }
            } catch (e: Exception) {
                Log.e("LoggyCameraManager", "Error querying logical camera $logicalId", e)
            }
        }
        
        val distinctLenses = lenses.distinctBy { it.name }
        return distinctLenses.sortedWith(compareBy<CameraLens> { it.facing }.thenBy { it.focalLength })
    }
}
