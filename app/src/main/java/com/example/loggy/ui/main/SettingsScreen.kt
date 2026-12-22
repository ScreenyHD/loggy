package com.example.loggy.ui.main

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.loggy.theme.*

private enum class SettingsCategory(val title: String, val icon: ImageVector) {
    RECORD("RECORD", Icons.Default.Videocam),
    AUDIO("AUDIO", Icons.Default.Mic),
    MONITOR("MONITOR", Icons.Default.Assessment),
    SYSTEM("SYSTEM", Icons.Default.Memory)
}

@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    viewModel: MainScreenViewModel = viewModel()
) {
    val settings by viewModel.settingsFlow.collectAsState()
    val supportedRes by viewModel.supportedResolutions.collectAsState()
    val supportedFps by viewModel.supportedFpsList.collectAsState()
    val context = LocalContext.current

    var selectedCategory by remember { mutableStateOf(SettingsCategory.RECORD) }

    // Dynamic Hardware Audio Input Device Detection
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val inputDevices = remember(audioManager) { audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS) ?: emptyArray() }
    
    val hasUsbMic = remember(inputDevices) {
        inputDevices.any { 
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || 
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET || 
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET 
        }
    }
    
    val hasBtMic = remember(inputDevices) {
        inputDevices.any { 
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || 
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP 
        }
    }

    val disabledAudioSources = remember(hasUsbMic, hasBtMic) {
        buildSet {
            if (!hasUsbMic) add("External USB")
            if (!hasBtMic) add("Bluetooth")
        }
    }

    // Auto-fallback if currently selected option is unavailable
    LaunchedEffect(disabledAudioSources) {
        if (disabledAudioSources.contains(settings.audioSource)) {
            viewModel.updateSettings { it.copy(audioSource = "Internal Mic") }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CineSurfaceLowest)
            .displayCutoutPadding()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null,
                    tint = CinePrimary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "CAMERA SETTINGS",
                    color = CinePrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.sp
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                    tint = CineOnSurface
                )
            }
        }
        
        HorizontalDivider(color = CineOutline.copy(alpha = 0.3f), thickness = 1.dp)

        // Split Sidebar Layout
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            // LEFT SIDEBAR (Category Navigation)
            Column(
                modifier = Modifier
                    .width(160.dp)
                    .fillMaxHeight()
                    .background(Color(0x18000000))
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SettingsCategory.entries.forEach { category ->
                    val isSelected = category == selectedCategory
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) CinePrimary.copy(alpha = 0.18f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (isSelected) CinePrimary.copy(alpha = 0.6f) else Color.Transparent,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { selectedCategory = category }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = category.icon,
                            contentDescription = category.title,
                            tint = if (isSelected) CinePrimary else CineOutline,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = category.title,
                            color = if (isSelected) CinePrimary else CineOnSurface.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 0.5.sp
                        )
                    }
                }
            }

            VerticalDivider(color = CineOutline.copy(alpha = 0.2f), thickness = 1.dp)

            // RIGHT CONTENT PANEL
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                when (selectedCategory) {
                    SettingsCategory.RECORD -> {
                        SettingsSegmentedButton(
                            title = "VIDEO CODEC",
                            options = listOf("H.264", "H.265"),
                            selectedOption = settings.codec,
                            onOptionSelected = { newCodec -> viewModel.updateSettings { it.copy(codec = newCodec) } }
                        )

                        SettingsSegmentedButton(
                            title = "TARGET ENCODING BITRATE",
                            options = listOf("Standard", "Broadcast (50M)", "Cinema (100M)", "Max (150M)"),
                            selectedOption = settings.bitrate,
                            onOptionSelected = { newBitrate -> viewModel.updateSettings { it.copy(bitrate = newBitrate) } }
                        )

                        SettingsSegmentedButton(
                            title = "DISPLAY BRIGHTNESS",
                            options = listOf("Device Default", "Increased"),
                            selectedOption = settings.displayBrightnessMode,
                            onOptionSelected = { newMode -> viewModel.updateSettings { it.copy(displayBrightnessMode = newMode) } }
                        )

                        if (settings.displayBrightnessMode == "Increased") {
                            Text(
                                text = "Note: Increased mode overrides display brightness to 90%. It will affect battery life and device temperature dramatically.",
                                color = CinePrimary,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CineSurfaceContainer)
                                .clickable { viewModel.updateSettings { it.copy(autoDimPreview = !settings.autoDimPreview) } }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "AUTO DIM PREVIEW (AMOLED)",
                                    color = CineOnSurface,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "After 15s of recording inactivity, the camera preview dims to 100% black to reduce heat & battery usage. Touching anywhere wakes it instantly.",
                                    color = CineOutline,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp
                                )
                            }
                            Switch(
                                checked = settings.autoDimPreview,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = CineSurfaceLowest,
                                    checkedTrackColor = CinePrimary,
                                    uncheckedThumbColor = CineOutline,
                                    uncheckedTrackColor = CineSurfaceHigh
                                )
                            )
                        }


                    }

                    SettingsCategory.AUDIO -> {
                        SettingsSegmentedButton(
                            title = "AUDIO INPUT SOURCE (HARDWARE DETECTED)",
                            options = listOf("Internal Mic", "External USB", "Bluetooth"),
                            selectedOption = settings.audioSource,
                            disabledOptions = disabledAudioSources,
                            onOptionSelected = { src -> viewModel.updateSettings { it.copy(audioSource = src) } }
                        )
                        SettingsSegmentedButton(
                            title = "AUDIO ENCODING FORMAT",
                            options = listOf("AAC", "PCM"),
                            selectedOption = settings.audioFormat,
                            onOptionSelected = { fmt -> viewModel.updateSettings { it.copy(audioFormat = fmt) } }
                        )
                        SettingsSegmentedButton(
                            title = "AUDIO CHANNELS",
                            options = listOf("Mono", "Stereo"),
                            selectedOption = settings.audioType,
                            onOptionSelected = { type -> viewModel.updateSettings { it.copy(audioType = type) } }
                        )
                        SettingsSegmentedButton(
                            title = "SAMPLE RATE",
                            options = listOf("44.1 kHz", "48 kHz", "96 kHz"),
                            selectedOption = settings.sampleRate,
                            onOptionSelected = { sr -> viewModel.updateSettings { it.copy(sampleRate = sr) } }
                        )
                    }

                    SettingsCategory.MONITOR -> {
                        Text("ON-SCREEN MONITORING OVERLAYS", color = CineOutline, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SettingsToggle(
                                title = "HISTOGRAM WIDGET",
                                isOn = settings.showHistogram,
                                onToggle = { v -> viewModel.updateSettings { it.copy(showHistogram = v) } },
                                modifier = Modifier.weight(1f)
                            )
                            SettingsToggle(
                                title = "STORAGE STATUS",
                                isOn = settings.showStorageStatus,
                                onToggle = { v -> viewModel.updateSettings { it.copy(showStorageStatus = v) } },
                                modifier = Modifier.weight(1f)
                            )
                            SettingsToggle(
                                title = "AUDIO VU METERS",
                                isOn = settings.showAudioStatus,
                                onToggle = { v -> viewModel.updateSettings { it.copy(showAudioStatus = v) } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    SettingsCategory.SYSTEM -> {
                        Text("HARDWARE & DEVICE CAPABILITIES", color = CineOutline, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(CineSurfaceContainer, RoundedCornerShape(8.dp))
                                .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(8.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SystemInfoRow(label = "ANDROID OS VERSION", value = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                            SystemInfoRow(label = "DEVICE MODEL", value = "${Build.MANUFACTURER.uppercase()} ${Build.MODEL}")
                            SystemInfoRow(label = "SUPPORTED RESOLUTIONS", value = supportedRes.joinToString(", "))
                            SystemInfoRow(label = "SUPPORTED FRAME RATES", value = supportedFps.joinToString(", ") { "${it}fps" })
                            SystemInfoRow(label = "10-BIT HLG RECORDING", value = if (Build.VERSION.SDK_INT >= 33) "SUPPORTED (API 33+)" else "NOT SUPPORTED")
                            SystemInfoRow(label = "OPENGL ES VERSION", value = "3.0 ES (Recordable EGL Config)")
                        }

                        // COPYRIGHT & BUG REPORTING CARD
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(CinePrimary.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                .border(1.dp, CinePrimary.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = CinePrimary, modifier = Modifier.size(16.dp))
                                Text("VAJRA INFOTECH", color = CinePrimary, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                            }
                            Text(
                                "Licensed under the MIT License. © 2026 ScreenyHD.",
                                color = CineOnSurface.copy(alpha = 0.9f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                "Loggy is currently in pre-production closed testing. Please report any bugs or feedback with a detailed paragraph by emailing us at infotechvajra@gmail.com",
                                color = CineOutline,
                                fontSize = 10.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = CineOutline, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        Text(value, color = CineSecondaryFixed, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

@Composable
fun SettingsSegmentedButton(
    title: String,
    options: List<String>,
    selectedOption: String,
    disabledOptions: Set<String> = emptySet(),
    onOptionSelected: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = CineOutline, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selectedOption
                val isDisabled = disabledOptions.contains(option)
                val displayLabel = if (isDisabled) "$option (N/A)" else option
                
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                isDisabled -> CineSurfaceContainer.copy(alpha = 0.35f)
                                isSelected -> CinePrimary
                                else -> CineSurfaceContainer
                            }
                        )
                        .border(
                            1.dp,
                            when {
                                isDisabled -> Color(0x11FFFFFF)
                                isSelected -> CinePrimary
                                else -> Color(0x33FFFFFF)
                            },
                            RoundedCornerShape(6.dp)
                        )
                        .clickable(enabled = !isDisabled) { onOptionSelected(option) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = displayLabel,
                        color = when {
                            isDisabled -> CineOutline.copy(alpha = 0.35f)
                            isSelected -> CineSurfaceLowest
                            else -> CineOnSurface
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsToggle(
    title: String,
    isOn: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (isOn) CineSecondaryFixed.copy(alpha = 0.18f) else CineSurfaceContainer)
            .border(
                1.dp,
                if (isOn) CineSecondaryFixed.copy(alpha = 0.5f) else Color(0x33FFFFFF),
                RoundedCornerShape(6.dp)
            )
            .clickable { onToggle(!isOn) }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = if (isOn) CineSecondaryFixed else CineOnSurface.copy(alpha = 0.6f),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.3.sp
        )
    }
}
