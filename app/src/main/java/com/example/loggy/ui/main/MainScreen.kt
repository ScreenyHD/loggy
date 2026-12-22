package com.example.loggy.ui.main

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.example.loggy.camera.CameraLens
import com.example.loggy.camera.LoggyCameraManager
import com.example.loggy.theme.*
import com.example.loggy.ui.components.*
import kotlin.math.*

private val SHT_VALUES = listOf("24", "25", "30", "48", "50", "60", "96", "120", "240", "480", "1000", "2000", "4000", "8000", "16000", "32000")
private val ISO_STEPS = listOf(50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 12800)

fun displayValueForParam(
    param: String,
    fraction: Float,
    capabilities: com.example.loggy.camera.CameraCapabilities?,
    availableLenses: List<com.example.loggy.camera.CameraLens>,
    supportedFps: List<String>
): String = when (param) {
    "ZOOM" -> {
        val maxZoom = capabilities?.maxZoomRatio ?: 10.0f
        val zoomVal = 1.0f + fraction * (maxZoom - 1.0f)
        String.format("%.1fx", zoomVal)
    }
    "FPS"  -> {
        val fpsList = if (supportedFps.isNotEmpty()) supportedFps else listOf("24", "30", "60")
        fpsList[(fraction * (fpsList.size - 1)).roundToInt().coerceIn(0, fpsList.size - 1)]
    }
    "SHT"  -> {
        val minTimeNs = capabilities?.exposureTimeRange?.lower ?: 10000L
        val maxTimeNs = capabilities?.exposureTimeRange?.upper ?: 1000000000L
        val maxShtInt = (1000000000.0 / minTimeNs).toInt()
        val minShtInt = (1000000000.0 / maxTimeNs).toInt()
        val shtList = SHT_VALUES.map { it.toInt() }.filter { it in minShtInt..maxShtInt }.ifEmpty { listOf(60, 1000, 2000, 4000, 8000) }
        val sht = shtList[(fraction * (shtList.size - 1)).roundToInt().coerceIn(0, shtList.size - 1)]
        "1/$sht"
    }
    "FOC"  -> {
        val minFocus = capabilities?.minFocusDistance
        if (minFocus == null || minFocus == 0f || fraction < 0.02f) {
            "INF"
        } else {
            val diopters = fraction * minFocus
            val meters = 1.0f / diopters
            if (meters >= 10f) String.format("%.1fm", meters) else String.format("%.2fm", meters)
        }
    }
    "ISO"  -> {
        val minIso = capabilities?.isoRange?.lower ?: 50
        val maxIso = capabilities?.isoRange?.upper ?: 6400
        val validSteps = ISO_STEPS.filter { it in minIso..maxIso }.ifEmpty { listOf(minIso, maxIso) }
        val chosen = validSteps[(fraction * (validSteps.size - 1)).roundToInt().coerceIn(0, validSteps.size - 1)]
        chosen.toString()
    }
    "WB"   -> { val wb = (2000 + fraction * 8000).roundToInt(); "${(wb / 100) * 100}K" }
    "EV"   -> {
        val minIndex = capabilities?.exposureCompensationRange?.lower ?: -6
        val maxIndex = capabilities?.exposureCompensationRange?.upper ?: 6
        val step = capabilities?.exposureCompensationStep ?: 0.33333334f
        val minEv = minIndex * step
        val maxEv = maxIndex * step
        val evVal = minEv + fraction * (maxEv - minEv)
        String.format("%+.1f", evVal)
    }
    "TINT" -> {
        val tint = ((fraction - 0.5f) * 60f).roundToInt()
        if (tint == 0) "0" else String.format("%+d", tint)
    }
    else   -> "${(fraction * 100).roundToInt()}%"
}

fun isoToFraction(iso: Int, capabilities: com.example.loggy.camera.CameraCapabilities?): Float {
    val minIso = capabilities?.isoRange?.lower ?: 50
    val maxIso = capabilities?.isoRange?.upper ?: 6400
    val validSteps = ISO_STEPS.filter { it in minIso..maxIso }.ifEmpty { listOf(minIso, maxIso) }
    var index = validSteps.indexOfFirst { it >= iso }
    if (index == -1) index = validSteps.size - 1
    return (index.toFloat() / (validSteps.size - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
}

fun shutterNsToFraction(shutterNs: Long, capabilities: com.example.loggy.camera.CameraCapabilities?): Float {
    if (shutterNs <= 0) return 0f
    val minTimeNs = capabilities?.exposureTimeRange?.lower ?: 10000L
    val maxTimeNs = capabilities?.exposureTimeRange?.upper ?: 1000000000L
    val maxShtInt = (1000000000.0 / minTimeNs).toInt()
    val minShtInt = (1000000000.0 / maxTimeNs).toInt()
    val shtList = SHT_VALUES.map { it.toInt() }.filter { it in minShtInt..maxShtInt }.ifEmpty { listOf(60, 1000, 2000, 4000, 8000) }
    val shtInt = (1000000000.0 / shutterNs).toInt()
    var index = shtList.indexOfFirst { it >= shtInt }
    if (index == -1) index = shtList.size - 1
    return (index.toFloat() / (shtList.size - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
}

fun focusDistanceToFraction(dist: Float, capabilities: com.example.loggy.camera.CameraCapabilities?): Float {
    val minFocus = capabilities?.minFocusDistance ?: 0f
    if (minFocus == 0f) return 0f
    val frac = dist / minFocus
    return frac.coerceIn(0.0f, 1.0f)
}

fun wbTempToFraction(temp: Int): Float {
    return ((temp - 2000f) / 8000f).coerceIn(0f, 1f)
}

fun tintToFraction(tint: Float): Float {
    return ((tint + 30f) / 60f).coerceIn(0f, 1f)
}

private val LEFT_PARAMS  = setOf("ZOOM", "FPS", "SHT", "FOC")
private val RIGHT_PARAMS = setOf("ISO", "WB", "EV", "TINT")

@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit,
    viewModel: MainScreenViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val appSettings by viewModel.settingsFlow.collectAsState()
    val audioLevels by viewModel.audioLevels.collectAsState()
    val storageInfo by viewModel.storageInfo.collectAsState()
    val gyroOrientation by viewModel.gyroOrientation.collectAsState()
    val histogramBins by viewModel.histogramBins.collectAsState()
    val supportedRes by viewModel.supportedResolutions.collectAsState()
    val supportedFps by viewModel.supportedFpsList.collectAsState()
    val thermalInfo by viewModel.thermalInfo.collectAsState()

    val cpuTempText = remember(thermalInfo) {
        if (thermalInfo.cpuTempC != null) {
            "${thermalInfo.cpuTempC!!.toInt()}°C"
        } else if (thermalInfo.cpuThermalStatus != null) {
            thermalInfo.cpuThermalStatus
        } else null
    }

    val cpuTempColor = remember(thermalInfo) {
        val temp = thermalInfo.cpuTempC
        val status = thermalInfo.cpuThermalStatus
        when {
            temp != null -> when {
                temp >= 55f -> Color(0xFFFF5252)
                temp >= 45f -> Color(0xFFFF9800)
                temp >= 38f -> Color(0xFFFFD54F)
                else        -> CineSecondaryFixed
            }
            status != null -> when (status) {
                "CRIT", "EMERG", "SHUT" -> Color(0xFFFF5252)
                "HOT"                   -> Color(0xFFFF9800)
                "WARM"                  -> Color(0xFFFFD54F)
                else                    -> CineSecondaryFixed
            }
            else -> CineSecondaryFixed
        }
    }

    val batteryTempText = remember(thermalInfo) {
        if (thermalInfo.batteryTempC != null) {
            "${thermalInfo.batteryTempC!!.toInt()}°C"
        } else null
    }

    val batteryTempColor = remember(thermalInfo) {
        val temp = thermalInfo.batteryTempC
        when {
            temp != null -> when {
                temp >= 45f -> Color(0xFFFF5252)
                temp >= 40f -> Color(0xFFFF9800)
                temp >= 36f -> Color(0xFFFFD54F)
                else        -> CineSecondaryFixed
            }
            else -> CineSecondaryFixed
        }
    }

    var isRecording by remember { mutableStateOf(false) }
    var timecode    by remember { mutableStateOf("00:00:00:00") }

    var isPreviewDimmed by remember { mutableStateOf(false) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isRecording, appSettings.autoDimPreview, lastInteractionTime) {
        if (isRecording && appSettings.autoDimPreview) {
            delay(15_000L)
            isPreviewDimmed = true
        } else {
            isPreviewDimmed = false
        }
    }

    val blackAlpha by animateFloatAsState(
        targetValue = if (isPreviewDimmed) 1.0f else 0.0f,
        animationSpec = if (isPreviewDimmed) tween(durationMillis = 1000) else snap(),
        label = "AutoDimBlackoutAlpha"
    )

    var expandedMenu by remember { mutableStateOf<String?>(null) }
    var showTesterDialog by remember(appSettings.hasAcceptedTesterNotice) { mutableStateOf(!appSettings.hasAcceptedTesterNotice) }
    
    val selectedSideOptions = remember { 
        mutableStateMapOf<String, Set<String>>(
            "STAB" to setOf(appSettings.stabilization),
            "DISPLAY" to appSettings.displayTools.split(",").filter { it.isNotEmpty() }.toSet(),
            "TOOLS" to buildSet {
                if (appSettings.lensCorrection) add("Lens Corr")
                if (appSettings.reduceNoise) add("Noise Red")
                if (appSettings.increaseSharpening) add("Sharpen")
            }.ifEmpty { setOf("icon:Close") },
            "LENS" to setOf(appSettings.activeLens),
            "RES" to setOf(appSettings.resolution),
            "RATIO" to setOf(appSettings.aspectRatio),
            "PROFILE" to setOf(appSettings.colorSpace),
            "BIT" to setOf(appSettings.bitDepth)
        ) 
    }
    
    // Sync settings changes from ViewModel
    LaunchedEffect(appSettings.resolution, appSettings.colorSpace, appSettings.aspectRatio, appSettings.bitDepth) {
        if (appSettings.bitDepth == "8-bit" && appSettings.colorSpace != "Rec.709") {
            viewModel.updateSettings { it.copy(colorSpace = "Rec.709") }
        } else if (appSettings.bitDepth == "10-bit" && appSettings.colorSpace == "Rec.709") {
            viewModel.updateSettings { it.copy(colorSpace = "Rec.2020") }
        }
        selectedSideOptions["RES"] = setOf(appSettings.resolution)
        selectedSideOptions["PROFILE"] = setOf(appSettings.colorSpace)
        selectedSideOptions["RATIO"] = setOf(appSettings.aspectRatio)
        selectedSideOptions["BIT"] = setOf(appSettings.bitDepth)
    }

    val lockedParams = remember { 
        mutableStateMapOf<String, Boolean>(
            "ISO" to appSettings.isIsoLocked,
            "SHT" to appSettings.isShtLocked,
            "FOC" to appSettings.isFocLocked,
            "WB" to appSettings.isWbLocked,
            "EV" to appSettings.isEvLocked,
            "TINT" to appSettings.isTintLocked
        ) 
    }

    var cameraCapabilities by remember { mutableStateOf<com.example.loggy.camera.CameraCapabilities?>(null) }
    var availableLenses by remember { mutableStateOf<List<CameraLens>>(emptyList()) }
    
    val context       = LocalContext.current
    val cameraManager = remember { LoggyCameraManager(context) }

    val liveIso by cameraManager.liveIso.collectAsState()
    val liveShutter by cameraManager.liveShutter.collectAsState()
    val liveFocus by cameraManager.liveFocusDistance.collectAsState()
    val liveWbTemp by cameraManager.liveWbTemp.collectAsState()
    val liveTint by cameraManager.liveTint.collectAsState()
    val detectedFaces by cameraManager.detectedFaces.collectAsState()
    var isFaceAfEnabled by remember { mutableStateOf(appSettings.isFaceAfEnabled) }

    LaunchedEffect(isFaceAfEnabled) {
        cameraManager.isFaceAfEnabled = isFaceAfEnabled
    }

    val lensNames = remember(availableLenses) {
        if (availableLenses.isNotEmpty()) availableLenses.map { it.name } else listOf("WIDE")
    }

    val leftSideMenus = listOf(
        "LENS" to lensNames,
        "RES" to supportedRes,
        "RATIO" to listOf("2:1", "16:9", "4:3", "2.35:1", "2.66:1"),
        "PROFILE" to if (appSettings.bitDepth == "8-bit") listOf("Rec.709") else listOf("Rec.2020", "S-Log3", "LOG-C", "V-Log")
    )

    var activeLeftParam by remember { mutableStateOf<String?>(null) }
    var activeRightParam by remember { mutableStateOf<String?>(null) }
    val paramFractions = remember {
        mutableStateMapOf(
            "ZOOM" to appSettings.zoomFrac,
            "FPS"  to appSettings.fpsFrac,
            "SHT"  to appSettings.shtFrac,
            "FOC"  to appSettings.focFrac,
            "ISO"  to appSettings.isoFrac,
            "WB"   to appSettings.wbFrac,
            "EV"   to appSettings.evFrac,
            "TINT" to appSettings.tintFrac
        )
    }

    LaunchedEffect(paramFractions.toMap(), lockedParams.toMap(), isFaceAfEnabled, selectedSideOptions.toMap()) {
        kotlinx.coroutines.delay(500)
        viewModel.updateSettings { current ->
            current.copy(
                zoomFrac = paramFractions["ZOOM"] ?: 0f,
                fpsFrac = paramFractions["FPS"] ?: 0f,
                shtFrac = paramFractions["SHT"] ?: 0f,
                focFrac = paramFractions["FOC"] ?: 0f,
                isoFrac = paramFractions["ISO"] ?: 0f,
                wbFrac = paramFractions["WB"] ?: 0f,
                evFrac = paramFractions["EV"] ?: 0f,
                tintFrac = paramFractions["TINT"] ?: 0f,
                isIsoLocked = lockedParams["ISO"] == true,
                isShtLocked = lockedParams["SHT"] == true,
                isFocLocked = lockedParams["FOC"] == true,
                isWbLocked = lockedParams["WB"] == true,
                isEvLocked = lockedParams["EV"] == true,
                isTintLocked = lockedParams["TINT"] == true,
                isFaceAfEnabled = isFaceAfEnabled,
                activeLens = selectedSideOptions["LENS"]?.firstOrNull() ?: "WIDE",
                displayTools = selectedSideOptions["DISPLAY"]?.joinToString(",") ?: "icon:Close",
                stabilization = selectedSideOptions["STAB"]?.firstOrNull() ?: "Off"
            )
        }
    }


    var selectedCameraId by remember { mutableStateOf<String?>(null) }
    var previewSurface   by remember { mutableStateOf<android.view.Surface?>(null) }
    var resumeTrigger    by remember { mutableStateOf(0) }

    val rightSideMenus = remember(selectedCameraId) {
        val menus = mutableListOf(
            "STAB" to listOf("Off", "Optic", "Standard"),
            "DISPLAY" to listOf("icon:Grid3x3", "icon:Crop", "icon:Details", "icon:Explore", "icon:Lens"),
            "TOOLS" to listOf("Lens Corr", "Noise Red", "Sharpen")
        )
        if (cameraManager.is10BitSupported(selectedCameraId)) {
            menus.add("BIT" to listOf("10-bit", "8-bit"))
        } else {
            menus.add("BIT" to listOf("8-bit"))
        }
        menus
    }
    
    LaunchedEffect(liveIso) {
        if (lockedParams["ISO"] != true) {
            paramFractions["ISO"] = isoToFraction(liveIso, cameraCapabilities)
        }
    }
    LaunchedEffect(liveShutter) {
        if (lockedParams["SHT"] != true) {
            paramFractions["SHT"] = shutterNsToFraction(liveShutter, cameraCapabilities)
        }
    }
    LaunchedEffect(liveFocus) {
        if (lockedParams["FOC"] != true) {
            paramFractions["FOC"] = focusDistanceToFraction(liveFocus, cameraCapabilities)
        }
    }
    LaunchedEffect(liveWbTemp) {
        if (lockedParams["WB"] != true && lockedParams["TINT"] != true) {
            paramFractions["WB"] = wbTempToFraction(liveWbTemp)
        }
    }
    LaunchedEffect(liveTint) {
        if (lockedParams["WB"] != true && lockedParams["TINT"] != true) {
            paramFractions["TINT"] = tintToFraction(liveTint)
        }
    }

    // Clean Single-Thread Lifecycle Management to eliminate startup camera race conditions
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                cameraManager.closeCamera()
            } else if (event == Lifecycle.Event.ON_RESUME) {
                resumeTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasAudioPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perms ->
        hasCameraPermission = perms[Manifest.permission.CAMERA] ?: hasCameraPermission
        hasAudioPermission  = perms[Manifest.permission.RECORD_AUDIO] ?: hasAudioPermission
    }
    LaunchedEffect(Unit) {
        val toRequest = buildList {
            if (!hasCameraPermission) add(Manifest.permission.CAMERA)
            if (!hasAudioPermission)  add(Manifest.permission.RECORD_AUDIO)
        }
        if (toRequest.isNotEmpty()) permissionLauncher.launch(toRequest.toTypedArray())
    }

    DisposableEffect(Unit) {
        cameraManager.startBackgroundThread()
        onDispose { cameraManager.closeCamera(); cameraManager.stopBackgroundThread() }
    }

    LaunchedEffect(hasCameraPermission) {
        if (hasCameraPermission) {
            val lenses = cameraManager.getAvailableLenses()
            availableLenses = lenses
            if (selectedCameraId == null && lenses.isNotEmpty()) {
                selectedCameraId = (lenses.find { it.name == "WIDE" } ?: lenses.first()).id
            }
        }
    }
    
    LaunchedEffect(selectedCameraId) {
        if (selectedCameraId != null) {
            cameraCapabilities = cameraManager.getActiveCameraCapabilities(selectedCameraId)
        }
    }

    // Switch Lens when changed in side menu
    LaunchedEffect(selectedSideOptions["LENS"], availableLenses) {
        val chosenLensName = selectedSideOptions["LENS"]?.firstOrNull()
        if (chosenLensName != null && availableLenses.isNotEmpty()) {
            val targetLens = availableLenses.find { it.name == chosenLensName }
            if (targetLens != null) {
                if (selectedCameraId != targetLens.id) {
                    selectedCameraId = targetLens.id
                }
                val minZoom = cameraCapabilities?.minZoomRatio ?: (if (chosenLensName == "U-WIDE") 0.5f else 1.0f)
                paramFractions["ZOOM"] = 0.0f
                cameraManager.setZoomRatio(minZoom)
            }
        }
    }

    val currentLogProfileStr = selectedSideOptions["PROFILE"]?.firstOrNull() ?: appSettings.colorSpace

    // Update Zoom ratio on camera manager immediately
    LaunchedEffect(paramFractions["ZOOM"], selectedSideOptions["LENS"], cameraCapabilities) {
        val chosenLensName = selectedSideOptions["LENS"]?.firstOrNull() ?: "WIDE"
        val minZoom = cameraCapabilities?.minZoomRatio ?: (if (chosenLensName == "U-WIDE") 0.5f else 1.0f)
        val maxZoom = (cameraCapabilities?.maxZoomRatio ?: 10.0f).coerceAtLeast(1.0f)
        val frac = paramFractions["ZOOM"] ?: 0.0f
        val ratio = minZoom + frac * (maxZoom - minZoom)
        cameraManager.setZoomRatio(ratio)
    }

    LaunchedEffect(selectedSideOptions["STAB"], appSettings.lensCorrection, appSettings.reduceNoise, appSettings.increaseSharpening, currentLogProfileStr) {
        val stab = selectedSideOptions["STAB"]?.firstOrNull() ?: "Off"
        cameraManager.setStabilizationMode(stab)
        cameraManager.setEnhancements(appSettings.lensCorrection, appSettings.reduceNoise, appSettings.increaseSharpening)
    }

    LaunchedEffect(currentLogProfileStr) {
        cameraManager.setLogProfile(currentLogProfileStr)
    }

    var debouncedFps by remember { mutableIntStateOf(30) }
    val effectiveSupportedFps = supportedFps

    val fpsFrac = paramFractions["FPS"] ?: 0.0f
    val fpsList = remember(effectiveSupportedFps) {
        if (effectiveSupportedFps.isNotEmpty()) effectiveSupportedFps.mapNotNull { it.toIntOrNull() } else listOf(24, 30)
    }
    val currentSelectedFps = remember(fpsFrac, fpsList) {
        fpsList[(fpsFrac * (fpsList.size - 1)).roundToInt().coerceIn(0, fpsList.size - 1)]
    }

    LaunchedEffect(currentSelectedFps) {
        if (debouncedFps != currentSelectedFps) {
            kotlinx.coroutines.delay(200)
            debouncedFps = currentSelectedFps
        }
    }

    LaunchedEffect(fpsList) {
        if (fpsList.isNotEmpty() && !fpsList.contains(debouncedFps)) {
            val closest = fpsList.minByOrNull { kotlin.math.abs(it - debouncedFps) } ?: 30
            debouncedFps = closest
            val index = fpsList.indexOf(closest)
            if (index >= 0 && fpsList.size > 1) {
                paramFractions["FPS"] = index.toFloat() / (fpsList.size - 1)
            }
        }
    }

    val capabilities = cameraCapabilities
    val aeLocked = lockedParams["ISO"] == true || lockedParams["SHT"] == true
    
    val isoFrac = paramFractions["ISO"] ?: 0.11f
    val minIso = capabilities?.isoRange?.lower ?: 50
    val maxIso = capabilities?.isoRange?.upper ?: 6400
    val validIsoSteps = ISO_STEPS.filter { it in minIso..maxIso }.ifEmpty { listOf(minIso, maxIso) }
    val manualIso = if (aeLocked) validIsoSteps[(isoFrac * (validIsoSteps.size - 1)).roundToInt().coerceIn(0, validIsoSteps.size - 1)] else null
    
    val shtFrac = paramFractions["SHT"] ?: 0.01f
    val minTimeNs = capabilities?.exposureTimeRange?.lower ?: 10000L
    val maxTimeNs = capabilities?.exposureTimeRange?.upper ?: 1000000000L
    val maxShtInt = (1000000000.0 / minTimeNs).toInt()
    val minShtInt = (1000000000.0 / maxTimeNs).toInt()
    val shtList = SHT_VALUES.map { it.toInt() }.filter { it in minShtInt..maxShtInt }.ifEmpty { listOf(60, 1000, 2000, 4000, 8000) }
    val shtVal = shtList[(shtFrac * (shtList.size - 1)).roundToInt().coerceIn(0, shtList.size - 1)]
    val manualExposureTimeNs = if (aeLocked) 1000000000L / shtVal else null
    
    val wbLocked = lockedParams["WB"] == true || lockedParams["TINT"] == true
    val wbFrac = paramFractions["WB"] ?: 0.5f
    val manualWbTemp = if (wbLocked) (2000 + wbFrac * 8000).roundToInt() else null
    val manualTint = if (wbLocked) paramFractions["TINT"] ?: 0.5f else null
    
    val evFrac = paramFractions["EV"] ?: 0.5f
    val minIndex = capabilities?.exposureCompensationRange?.lower ?: -6
    val maxIndex = capabilities?.exposureCompensationRange?.upper ?: 6
    val manualEv = (minIndex + evFrac * (maxIndex - minIndex)).roundToInt()

    val focFrac = paramFractions["FOC"] ?: 0.0f
    val minFocusDistance = capabilities?.minFocusDistance ?: 0f
    val manualFocusDistance = if (lockedParams["FOC"] == true && minFocusDistance > 0f) {
        minFocusDistance * focFrac
    } else null

    var isInitialSessionReady by remember { mutableStateOf(false) }
    LaunchedEffect(cameraCapabilities) {
        if (cameraCapabilities != null && !isInitialSessionReady) {
            kotlinx.coroutines.delay(250)
            isInitialSessionReady = true
        }
    }

    LaunchedEffect(manualIso, manualExposureTimeNs, manualWbTemp, manualTint, manualFocusDistance, debouncedFps, manualEv, isInitialSessionReady, cameraCapabilities) {
        if (capabilities != null && isInitialSessionReady) {
            cameraManager.updateManualControls(
                iso = manualIso,
                exposureTimeNs = manualExposureTimeNs,
                wbTemp = manualWbTemp,
                tint = manualTint,
                focusDistance = manualFocusDistance,
                fps = debouncedFps,
                ev = manualEv
            )
        }
    }

    val profileIndex = when (currentLogProfileStr.uppercase()) {
        "S-LOG3" -> 1
        "LOG-C" -> 2
        "V-LOG" -> 3
        else -> 0 // Rec.709
    }

    // Single source of truth for Camera session start
    LaunchedEffect(selectedCameraId, previewSurface, resumeTrigger, appSettings.bitDepth, appSettings.aspectRatio) {
        if (hasCameraPermission && selectedCameraId != null && previewSurface != null) {
            try {
                cameraManager.closeCamera()
                kotlinx.coroutines.delay(300) // Give CameraService time to tear down previous session
                val lens = availableLenses.find { it.id == selectedCameraId }
                if (lens != null) {
                    cameraManager.updateZoomForLens(lens.name)
                    cameraManager.openCamera(lens.logicalId)
                    cameraManager.setBitDepth(appSettings.bitDepth)
                    cameraManager.setLogProfile(currentLogProfileStr)
                    cameraManager.setAspectRatio(appSettings.aspectRatio)
                    cameraManager.createCaptureSession(listOf(previewSurface!!), lens.physicalId)
                    cameraManager.startPreview(previewSurface!!)
                }
            } catch (e: Exception) {
                android.util.Log.e("MainScreen", "Camera start failed", e)
            }
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            var f = 0; var s = 0; var m = 0; var h = 0
            while (isRecording) {
                kotlinx.coroutines.delay(41L)
                f++
                if (f >= 24) { f = 0; s++; if (s >= 60) { s = 0; m++; if (m >= 60) { m = 0; h++ } } }
                timecode = String.format("%02d:%02d:%02d:%02d", h, m, s, f)
            }
        } else { timecode = "00:00:00:00" }
    }

    val displayZoom = displayValueForParam("ZOOM", paramFractions["ZOOM"] ?: 0.00f, cameraCapabilities, availableLenses, effectiveSupportedFps)
    val displayFps  = displayValueForParam("FPS",  paramFractions["FPS"]  ?: 0.00f, cameraCapabilities, availableLenses, effectiveSupportedFps)
    val displaySht  = displayValueForParam("SHT",  paramFractions["SHT"]  ?: 0.01f, cameraCapabilities, availableLenses, effectiveSupportedFps)
    val displayFoc  = displayValueForParam("FOC",  paramFractions["FOC"]  ?: 0.00f, cameraCapabilities, availableLenses, effectiveSupportedFps)
    val displayIso  = displayValueForParam("ISO",  paramFractions["ISO"]  ?: 0.11f, cameraCapabilities, availableLenses, effectiveSupportedFps)
    val displayWb   = displayValueForParam("WB",   paramFractions["WB"]   ?: 0.45f, cameraCapabilities, availableLenses, effectiveSupportedFps)
    val displayEv   = displayValueForParam("EV",   paramFractions["EV"]   ?: 0.50f, cameraCapabilities, availableLenses, effectiveSupportedFps)
    val displayTint = displayValueForParam("TINT", paramFractions["TINT"] ?: 0.50f, cameraCapabilities, availableLenses, effectiveSupportedFps)

    val onSurfaceReady: (android.graphics.SurfaceTexture) -> Unit = { st ->
        st.setDefaultBufferSize(1920, 1080)
        previewSurface = android.view.Surface(st)
    }

    fun hapticTap() {
        val vib = context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
        vib?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                it.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                it.vibrate(VibrationEffect.createOneShot(10, 30))
            } else {
                @Suppress("DEPRECATION") it.vibrate(10)
            }
        }
    }

    val activeGridSet = selectedSideOptions["DISPLAY"] ?: emptySet()
    val activeToolsSet = selectedSideOptions["TOOLS"] ?: emptySet()
    val activeRatio = selectedSideOptions["RATIO"]?.firstOrNull() ?: appSettings.aspectRatio
    val activeRes = selectedSideOptions["RES"]?.firstOrNull() ?: appSettings.resolution

    val showGyro = activeGridSet.contains("icon:Explore")

    LaunchedEffect(appSettings.lensCorrection, appSettings.reduceNoise, appSettings.increaseSharpening, currentLogProfileStr) {
        val isFlatLog = currentLogProfileStr.equals("LOG-C", ignoreCase = true) ||
                        currentLogProfileStr.equals("S-LOG3", ignoreCase = true) ||
                        currentLogProfileStr.equals("V-LOG", ignoreCase = true)
        val tools = mutableSetOf<String>()
        if (appSettings.lensCorrection) tools.add("Lens Corr")
        if (!isFlatLog) {
            if (appSettings.reduceNoise) tools.add("Noise Red")
            if (appSettings.increaseSharpening) tools.add("Sharpen")
        }
        selectedSideOptions["TOOLS"] = tools
    }

    val previewAspectRatio = remember(activeRatio) {
        when (activeRatio) {
            "4:3" -> 4f / 3f
            "2.35:1" -> 2.35f
            "2:1" -> 2.0f
            "2.66:1" -> 2.66f
            else -> 16f / 9f
        }
    }

    val currentWbFrac = paramFractions["WB"] ?: 0.5f
    val currentWbTemp = (2000 + currentWbFrac * 8000)
    val currentTintFrac = paramFractions["TINT"] ?: 0.5f
    val currentTintVal = (currentTintFrac - 0.5f) * 60f

    val isFrontCamera = (selectedSideOptions["LENS"]?.firstOrNull() == "FRONT" || availableLenses.find { it.id == selectedCameraId }?.facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT)
    val is10BitCapable = remember(selectedCameraId, availableLenses) {
        val lens = availableLenses.find { it.id == selectedCameraId }
        val idToCheck = lens?.logicalId ?: selectedCameraId
        cameraManager.is10BitSupported(idToCheck)
    }
    val is10BitModeActive = is10BitCapable

    // Only apply manual shader WB if WB is locked by user; in AUTO mode, ISP handles natural AWB
    val wbTempPassed = if (wbLocked) currentWbTemp else 5500f
    val tintPassed = if (wbLocked) currentTintVal else 0f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isRecording, appSettings.autoDimPreview) {
                if (isRecording && appSettings.autoDimPreview) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Press || event.type == PointerEventType.Move) {
                                lastInteractionTime = System.currentTimeMillis()
                                if (isPreviewDimmed) {
                                    isPreviewDimmed = false
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // ── LAYER 0: Camera Preview ──────────────────────────────────────────
        if (hasCameraPermission) {
            Box(
                modifier = Modifier
                    .aspectRatio(previewAspectRatio)
                    .align(Alignment.Center)
            ) {
                CameraPreviewSurface(
                    onSurfaceReady = onSurfaceReady,
                    logProfile     = profileIndex,
                    codec          = appSettings.codec,
                    isManualWb     = wbLocked,
                    wbTemp         = wbTempPassed,
                    tint           = tintPassed,
                    resolution     = activeRes,
                    aspectRatio    = activeRatio,
                    bitDepth       = appSettings.bitDepth,
                    fps            = debouncedFps,
                    is10BitCapable = is10BitModeActive,
                    isFocusPeakingEnabled = activeGridSet.contains("icon:Lens"),
                    isFrontCamera  = isFrontCamera,
                    detectedFaces  = detectedFaces,
                    isFaceAfEnabled = isFaceAfEnabled,
                    isRecording        = isRecording,
                    hasAudioPermission = hasAudioPermission,
                    bitrateBps         = appSettings.bitrateBps,
                    isStereo       = appSettings.isStereoAudio,
                    sampleRateHz   = appSettings.sampleRateHz,
                    audioSourceInt = appSettings.audioSourceInt,
                    onAudioLevelsUpdated = { l, r -> viewModel.updateAudioLevels(l, r) },
                    onHistogramBinsUpdated = { bins -> viewModel.updateHistogramBins(bins) },
                    onTapToFocus = { xNorm, yNorm, w, h ->
                        if (!isPreviewDimmed && lockedParams["FOC"] != true) {
                            val adjustedX = if (isFrontCamera) (1f - xNorm) else xNorm
                            cameraManager.triggerTapToFocus(adjustedX, yNorm, w, h)
                            hapticTap()
                        }
                    },
                    onZoomPinch = { delta ->
                        val currentFrac = paramFractions["ZOOM"] ?: 0.0f
                        val newFrac = (currentFrac + (delta - 1.0f) * 0.5f).coerceIn(0.0f, 1.0f)
                        paramFractions["ZOOM"] = newFrac
                    },
                    onRecordingCompleted = { viewModel.loadMediaFiles() },
                    modifier       = Modifier.fillMaxSize()
                )

                // AMOLED Auto Dim Blackout Overlay (OLED subpixels power off)
                if (blackAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = blackAlpha))
                    )
                }
            }
        }

        // ── Multi-grid & Aspect Ratio Overlay ─────────────────────────────────
        GridOverlay(
            gridOptions = activeGridSet,
            aspectRatio = activeRatio,
            modifier = Modifier.aspectRatio(previewAspectRatio).align(Alignment.Center)
        )

        // ── Gyro Level Overlay ────────────────────────────────────────────────
        if (showGyro) {
            GyroOverlay(
                pitch = gyroOrientation.first,
                roll = gyroOrientation.second,
                modifier = Modifier.aspectRatio(previewAspectRatio).align(Alignment.Center)
            )
        }

        // ── LAYER 1: Screen-edge scrims ───────────────────────────────────────
        Box(
            modifier = Modifier.fillMaxWidth().height(110.dp).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color(0xD9000000), Color(0x77000000), Color.Transparent)))
        )
        Box(
            modifier = Modifier.fillMaxWidth().height(80.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
        )

        // ── LAYER 2: Top Bar ──────────────────────────────────────────────────
        LoggyTopBar(
            isRecording  = isRecording,
            timecode     = timecode,
            logProfile   = currentLogProfileStr,
            zoom = displayZoom, fps = displayFps, sht = displaySht, foc = displayFoc,
            iso  = displayIso,  wb  = displayWb,  ev  = displayEv,  tint = displayTint,
            activeParam   = activeLeftParam ?: activeRightParam,
            onParamTapped = { param ->
                if (!isRecording || param != "FPS") {
                    hapticTap()
                    if (param in LEFT_PARAMS) {
                        activeLeftParam = if (activeLeftParam == param) null else param
                    } else {
                        activeRightParam = if (activeRightParam == param) null else param
                    }
                }
            },
            onRecordToggle = { 
                hapticTap()
                if (isRecording) {
                    isRecording = false
                    isPreviewDimmed = false
                } else {
                    activeLeftParam = null
                    activeRightParam = null
                    expandedMenu = null
                    lastInteractionTime = System.currentTimeMillis()
                    isPreviewDimmed = false
                    isRecording = true
                }
            },
            onSettingsClick = { if (!isRecording) { hapticTap(); onItemClick(com.example.loggy.Settings) } },
            onMediaClick = { if (!isRecording) { hapticTap(); onItemClick(com.example.loggy.Media) } },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // ── LAYER 2: Arc Slider Overlay ───────────────────────────────────────
        AnimatedVisibility(
            visible = activeLeftParam != null,
            enter   = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { -it / 2 },
            exit    = fadeOut(tween(150)) + slideOutHorizontally(tween(180)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(top = 48.dp, start = 80.dp)
                .displayCutoutPadding()
        ) {
            val param = activeLeftParam ?: "ZOOM"
            Box(contentAlignment = Alignment.Center) {
                CurvedArcSlider(
                    paramName         = param,
                    displayValue      = displayValueForParam(param, paramFractions[param] ?: 0.5f, cameraCapabilities, availableLenses, effectiveSupportedFps),
                    fraction          = paramFractions[param] ?: 0.5f,
                    isLeftSide        = true,
                    isLocked          = lockedParams[param] == true,
                    onFractionChanged = { frac ->
                        paramFractions[param] = frac
                        if (lockedParams[param] != true) lockedParams[param] = true
                    },
                    onDragEnd         = {
                        if (param == "FPS") {
                            debouncedFps = currentSelectedFps
                        }
                    },
                    onLockTapped      = { },
                    onAutoTapped      = { }
                )

                if (param in setOf("FOC", "SHT")) {
                Column(
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val isLocked = lockedParams[param] == true
                    Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(if (isLocked) CinePrimary else Color.DarkGray.copy(alpha=0.6f)).clickable { 
                        lockedParams[param] = !isLocked
                        hapticTap()
                    }, contentAlignment = Alignment.Center) {
                        Icon(imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen, contentDescription = "Lock", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    
                    Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(if (!isLocked && !isFaceAfEnabled) CinePrimary else Color.DarkGray.copy(alpha=0.6f)).clickable {
                        paramFractions[param] = 0.0f
                        lockedParams[param] = false
                        isFaceAfEnabled = false
                        if (param == "FOC") {
                            cameraManager.resetFocusToAuto()
                        }
                        hapticTap()
                    }, contentAlignment = Alignment.Center) {
                        Text("A", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }

                    if (param == "FOC") {
                        Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(if (isFaceAfEnabled) CinePrimary else Color.DarkGray.copy(alpha=0.6f)).clickable {
                            isFaceAfEnabled = !isFaceAfEnabled
                            if (isFaceAfEnabled) {
                                lockedParams[param] = false
                                paramFractions[param] = 0.0f
                            } else {
                                cameraManager.resetFocusToAuto()
                            }
                            hapticTap()
                        }, contentAlignment = Alignment.Center) {
                            Icon(imageVector = Icons.Default.Face, contentDescription = "Face AF", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                }
            }
        }

        AnimatedVisibility(
            visible = activeRightParam != null,
            enter   = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 2 },
            exit    = fadeOut(tween(150)) + slideOutHorizontally(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = 48.dp, end = 80.dp)
                .displayCutoutPadding()
        ) {
            val param = activeRightParam ?: "ISO"
            Box(contentAlignment = Alignment.Center) {
                CurvedArcSlider(
                    paramName         = param,
                    displayValue      = displayValueForParam(param, paramFractions[param] ?: 0.5f, cameraCapabilities, availableLenses, effectiveSupportedFps),
                    fraction          = paramFractions[param] ?: 0.5f,
                    isLeftSide        = false,
                    isLocked          = lockedParams[param] == true,
                    onFractionChanged = { frac ->
                        paramFractions[param] = frac
                        if (param == "WB" || param == "TINT" || param == "ISO") {
                            lockedParams["WB"] = true
                            lockedParams["TINT"] = true
                            lockedParams[param] = true
                        } else if (lockedParams[param] != true) {
                            lockedParams[param] = true
                        }
                    },
                    onDragEnd         = { },
                    onLockTapped      = { },
                    onAutoTapped      = { }
                )
                
                if (param in setOf("ISO", "WB", "TINT")) {
                Column(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val isLocked = lockedParams[param] == true
                    Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(if (isLocked) CinePrimary else Color.DarkGray.copy(alpha=0.6f)).clickable { 
                        lockedParams[param] = !isLocked
                        hapticTap()
                    }, contentAlignment = Alignment.Center) {
                        Icon(imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen, contentDescription = "Lock", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    
                    Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(if (!isLocked) CinePrimary else Color.DarkGray.copy(alpha=0.6f)).clickable {
                        paramFractions[param] = 0.5f
                        lockedParams[param] = false
                        if (param == "WB" || param == "TINT") {
                            lockedParams["WB"] = false
                            lockedParams["TINT"] = false
                        }
                        hapticTap()
                    }, contentAlignment = Alignment.Center) {
                        Text("A", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
                }
            }
        }

        // ── LAYER 2: Left Side Toggle Buttons (Disabled mid-recording) ───────
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 10.dp, top = 74.dp)
                .displayCutoutPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            for ((menuName, options) in leftSideMenus) {
                Row(
                    modifier = Modifier.height(IntrinsicSize.Min).defaultMinSize(minHeight = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    val selectedSet = selectedSideOptions[menuName] ?: setOf("Off")
                    val subLabelStr = if (selectedSet.isEmpty() || selectedSet.contains("icon:Close") || selectedSet.contains("Off")) {
                        "OFF"
                    } else if (selectedSet.size > 1) {
                        "MULTI"
                    } else {
                        val opt = selectedSet.first()
                        if (opt.startsWith("icon:")) {
                            when (opt.removePrefix("icon:")) {
                                "Grid3x3" -> "3X3"
                                "Crop" -> "GOLDEN"
                                "Details" -> "TRI"
                                "Explore" -> "GYRO"
                                "Add" -> "CROSS"
                                "CenterFocusStrong" -> "FOCUS"
                                else -> "ON"
                            }
                        } else opt.uppercase()
                    }

                    SideToggleChip(
                        label = menuName,
                        subLabel = subLabelStr,
                        isActive = expandedMenu == menuName || selectedSideOptions[menuName] != null,
                        isDisabled = isRecording && menuName in setOf("RES", "RATIO", "PROFILE", "LENS"),
                        onClick = {
                            if (!isRecording || menuName !in setOf("RES", "RATIO", "PROFILE", "LENS")) {
                                hapticTap()
                                if (expandedMenu == menuName) expandedMenu = null
                                else expandedMenu = menuName
                            }
                        }
                    )

                    AnimatedVisibility(
                        visible = expandedMenu == menuName,
                        enter = fadeIn(tween(200)),
                        exit = fadeOut(tween(200))
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(start = 12.dp)
                                .background(Color.Black, RoundedCornerShape(6.dp))
                                .border(1.dp, Color.Black, RoundedCornerShape(6.dp))
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (opt in options) {
                                val isOptSelected = selectedSideOptions[menuName]?.contains(opt) == true
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (isOptSelected) CinePrimary.copy(alpha = 0.2f) else Color.Transparent)
                                        .clickable { 
                                            hapticTap()
                                            selectedSideOptions[menuName] = setOf(opt)
                                            expandedMenu = null
                                            if (menuName == "RES") {
                                                viewModel.updateSettings { it.copy(resolution = opt) }
                                            } else if (menuName == "PROFILE") {
                                                viewModel.updateSettings { it.copy(colorSpace = opt) }
                                            } else if (menuName == "RATIO") {
                                                viewModel.updateSettings { it.copy(aspectRatio = opt) }
                                            }
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(opt, color = if (isOptSelected) CinePrimary else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── LAYER 2: Right Side Toggle Buttons ───────────────────────────────
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp, top = 74.dp)
                .displayCutoutPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End
        ) {
            for ((menuName, options) in rightSideMenus) {
                if (isRecording && menuName in setOf("TOOLS", "BIT")) continue
                Row(
                    modifier = Modifier.height(IntrinsicSize.Min).defaultMinSize(minHeight = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    AnimatedVisibility(
                        visible = expandedMenu == menuName,
                        enter = fadeIn(tween(200)),
                        exit = fadeOut(tween(200))
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .background(Color.Black, RoundedCornerShape(6.dp))
                                .border(1.dp, Color.Black, RoundedCornerShape(6.dp))
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (opt in options) {
                                val isOptSelected = selectedSideOptions[menuName]?.contains(opt) == true
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (isOptSelected) CinePrimary.copy(alpha = 0.2f) else Color.Transparent)
                                        .clickable { 
                                            hapticTap()
                                            val isMulti = menuName == "DISPLAY" || menuName == "TOOLS"
                                            if (isMulti) {
                                                if (menuName == "TOOLS" && opt != "Lens Corr") {
                                                    val isFlatLog = currentLogProfileStr.equals("LOG-C", ignoreCase = true) ||
                                                                    currentLogProfileStr.equals("S-LOG3", ignoreCase = true) ||
                                                                    currentLogProfileStr.equals("V-LOG", ignoreCase = true)
                                                    if (isFlatLog) {
                                                        android.widget.Toast.makeText(context, "Hardware NR & Sharpening are bypassed in flat Log profiles for grading.", android.widget.Toast.LENGTH_SHORT).show()
                                                        return@clickable
                                                    }
                                                }
                                                val current = selectedSideOptions[menuName]?.toMutableSet() ?: mutableSetOf()
                                                if (current.contains(opt)) {
                                                    current.remove(opt)
                                                } else {
                                                    current.add(opt)
                                                }
                                                if (menuName == "TOOLS") {
                                                    when (opt) {
                                                        "Lens Corr" -> viewModel.updateSettings { it.copy(lensCorrection = current.contains(opt)) }
                                                        "Noise Red" -> viewModel.updateSettings { it.copy(reduceNoise = current.contains(opt)) }
                                                        "Sharpen"   -> viewModel.updateSettings { it.copy(increaseSharpening = current.contains(opt)) }
                                                    }
                                                }
                                                selectedSideOptions[menuName] = current
                                            } else {
                                                selectedSideOptions[menuName] = setOf(opt)
                                                if (menuName == "BIT") {
                                                    if (opt == "10-bit" && currentSelectedFps > 30) {
                                                        debouncedFps = 30
                                                        paramFractions["FPS"] = 1.0f
                                                    }
                                                    viewModel.updateSettings { it.copy(bitDepth = opt) }
                                                }
                                                expandedMenu = null
                                            }
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (opt.startsWith("icon:")) {
                                        val iconName = opt.removePrefix("icon:")
                                        val icon = when(iconName) {
                                            "Grid3x3" -> Icons.Default.Grid3x3
                                            "Crop" -> Icons.Default.Crop
                                            "Details" -> Icons.Default.Details
                                            "Close" -> Icons.Default.Close
                                            "Explore" -> Icons.Default.Explore
                                            "Add" -> Icons.Default.Add
                                            "CenterFocusStrong" -> Icons.Default.CenterFocusStrong
                                            else -> Icons.Default.Build
                                        }
                                        Icon(imageVector = icon, contentDescription = iconName, tint = if (isOptSelected) CinePrimary else Color.White, modifier = Modifier.size(14.dp))
                                    } else {
                                        Text(opt, color = if (isOptSelected) CinePrimary else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    val selectedSet = selectedSideOptions[menuName] ?: setOf("Off")
                    val subLabelStr = if (selectedSet.isEmpty() || selectedSet.contains("icon:Close") || selectedSet.contains("Off")) {
                        "OFF"
                    } else if (selectedSet.size > 1) {
                        "MULTI"
                    } else {
                        val opt = selectedSet.first()
                        if (opt.startsWith("icon:")) {
                            when (opt.removePrefix("icon:")) {
                                "Grid3x3" -> "3X3"
                                "Crop" -> "GOLDEN"
                                "Details" -> "TRI"
                                "Explore" -> "GYRO"
                                "Add" -> "CROSS"
                                "CenterFocusStrong" -> "FOCUS"
                                else -> "ON"
                            }
                        } else opt.uppercase()
                    }

                    SideToggleChip(
                        label = menuName,
                        subLabel = subLabelStr,
                        isActive = expandedMenu == menuName || selectedSideOptions[menuName] != null,
                        isDisabled = isRecording && menuName == "STAB",
                        onClick = {
                            if (!isRecording || menuName != "STAB") {
                                hapticTap()
                                if (expandedMenu == menuName) expandedMenu = null
                                else expandedMenu = menuName
                            }
                        }
                    )
                }
            }
        }

        // ── LAYER 2: Bottom Bar (LIVE STORAGE & REMAINING DURATION, DUAL L/R AUDIO METERS, REAL GL HISTOGRAM, THERMAL INDICATORS)
        CineBottomBar(
            storagePercent    = storageInfo.usedPercent,
            remainingTimeText = storageInfo.remainingTimeText,
            isRecording       = isRecording,
            leftAudioPeak     = audioLevels.first,
            rightAudioPeak    = audioLevels.second,
            isStereo          = appSettings.isStereoAudio,
            histogramBins     = histogramBins,
            showHistogram     = appSettings.showHistogram,
            showStorage       = appSettings.showStorageStatus,
            showAudio         = appSettings.showAudioStatus,
            cpuTempText       = cpuTempText,
            cpuTempColor      = cpuTempColor,
            batteryTempText   = batteryTempText,
            batteryTempColor  = batteryTempColor,
            modifier          = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 6.dp)
        )

        // ── LAYER 3: Pre-Production Testers Welcome & Terms Dialog ───────────────────
        if (showTesterDialog) {
            val uriHandler = LocalUriHandler.current
            val termsUrl = "https://simple.vajra-infotech.com/product-loggy.html#terms-and-conditions"

            AlertDialog(
                onDismissRequest = {
                    showTesterDialog = false
                    viewModel.updateSettings { it.copy(hasAcceptedTesterNotice = true) }
                },
                modifier = Modifier.fillMaxWidth(0.72f).padding(16.dp),
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                containerColor = CineSurfaceContainer,
                titleContentColor = CinePrimary,
                textContentColor = CineOnSurface,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = CinePrimary)
                        Text(
                            "LOGGY PRE-PRODUCTION TEST & TERMS",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.sp
                        )
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Loggy is currently in pre-production phase. Thank you for being part of our early testers! As the app is under active development, it may be unstable or crash. Please report any issues with details by emailing us at infotechvajra@gmail.com.",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = CineOnSurface.copy(alpha = 0.9f)
                        )
                        Text(
                            "Before using our app, please review and accept our Terms & Conditions:",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CineOnSurface
                        )
                        Text(
                            termsUrl,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = CinePrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(CinePrimary.copy(alpha = 0.15f))
                                .clickable { uriHandler.openUri(termsUrl) }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { uriHandler.openUri(termsUrl) }
                    ) {
                        Text("VIEW TERMS", color = CinePrimary, fontWeight = FontWeight.Bold, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showTesterDialog = false
                            viewModel.updateSettings { it.copy(hasAcceptedTesterNotice = true) }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CinePrimary)
                    ) {
                        Text("I AGREE & CONTINUE", color = CineSurfaceLowest, fontWeight = FontWeight.Bold, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            )
        }
    }
}

@Composable
private fun SideToggleChip(
    label: String,
    subLabel: String?,
    isActive: Boolean,
    isDisabled: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(0.dp),
        modifier = Modifier
            .width(60.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (isActive && !isDisabled) CinePrimary.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(enabled = !isDisabled) { onClick() }
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (isDisabled) CineOutline.copy(alpha = 0.3f) else if (isActive) CinePrimary else CineOutline,
            fontSize = 7.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.5.sp
        )
        Text(
            text = subLabel ?: "OFF",
            color = if (isDisabled) CineOnSurface.copy(alpha = 0.3f) else if (isActive) CinePrimary else CineOnSurface,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}
