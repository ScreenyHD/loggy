package com.example.loggy.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface DataRepository {
    val settingsFlow: StateFlow<AppSettings>
    fun updateSettings(update: (AppSettings) -> AppSettings)
}

class DefaultDataRepository(context: Context) : DataRepository {
    private val prefs: SharedPreferences = context.getSharedPreferences("loggy_settings", Context.MODE_PRIVATE)
    
    private val _settingsFlow = MutableStateFlow(loadSettings())
    override val settingsFlow: StateFlow<AppSettings> = _settingsFlow.asStateFlow()

    private fun loadSettings(): AppSettings {
        return AppSettings(
            codec = prefs.getString("codec", "H.265") ?: "H.265",
            resolution = prefs.getString("resolution", "4K") ?: "4K",
            colorSpace = prefs.getString("colorSpace", "LOG-C") ?: "LOG-C",
            bitrate = prefs.getString("bitrate", "Cinema (100M)") ?: "Cinema (100M)",
            lensCorrection = prefs.getBoolean("lensCorrection", false),
            reduceNoise = prefs.getBoolean("reduceNoise", false),
            increaseSharpening = prefs.getBoolean("increaseSharpening", false),
            audioSource = prefs.getString("audioSource", "Internal Mic") ?: "Internal Mic",
            audioFormat = prefs.getString("audioFormat", "AAC") ?: "AAC",
            audioType = prefs.getString("audioType", "Stereo") ?: "Stereo",
            sampleRate = prefs.getString("sampleRate", "48 kHz") ?: "48 kHz",
            showHistogram = prefs.getBoolean("showHistogram", true),
            showStorageStatus = prefs.getBoolean("showStorageStatus", true),
            showAudioStatus = prefs.getBoolean("showAudioStatus", true),
            showBatteryStatus = prefs.getBoolean("showBatteryStatus", true),
            stabilization = prefs.getString("stabilization", "Off") ?: "Off",
            gridOption = prefs.getString("gridOption", "Off") ?: "Off",
            aspectRatio = prefs.getString("aspectRatio", "16:9") ?: "16:9",
            bitDepth = prefs.getString("bitDepth", "10-bit") ?: "10-bit",
            displayBrightnessMode = prefs.getString("displayBrightnessMode", "Device Default") ?: "Device Default",
            autoDimPreview = prefs.getBoolean("autoDimPreview", false),
            
            // UI selections
            activeLens = prefs.getString("activeLens", "WIDE") ?: "WIDE",
            displayTools = prefs.getString("displayTools", "icon:Close") ?: "icon:Close",
            isFaceAfEnabled = prefs.getBoolean("isFaceAfEnabled", false),
            hasAcceptedTesterNotice = prefs.getBoolean("hasAcceptedTesterNotice", false),
            
            // Parameter fractions
            zoomFrac = prefs.getFloat("zoomFrac", 0.00f),
            fpsFrac = prefs.getFloat("fpsFrac", 0.00f),
            shtFrac = prefs.getFloat("shtFrac", 0.01f),
            focFrac = prefs.getFloat("focFrac", 0.00f),
            isoFrac = prefs.getFloat("isoFrac", 0.11f),
            wbFrac = prefs.getFloat("wbFrac", 0.45f),
            evFrac = prefs.getFloat("evFrac", 0.50f),
            tintFrac = prefs.getFloat("tintFrac", 0.50f),
            
            // Parameter locks
            isIsoLocked = prefs.getBoolean("isIsoLocked", false),
            isShtLocked = prefs.getBoolean("isShtLocked", false),
            isFocLocked = prefs.getBoolean("isFocLocked", false),
            isWbLocked = prefs.getBoolean("isWbLocked", false),
            isEvLocked = prefs.getBoolean("isEvLocked", false),
            isTintLocked = prefs.getBoolean("isTintLocked", false)
        )
    }

    override fun updateSettings(update: (AppSettings) -> AppSettings) {
        val current = _settingsFlow.value
        val newSettings = update(current)
        _settingsFlow.value = newSettings
        
        prefs.edit().apply {
            putString("codec", newSettings.codec)
            putString("resolution", newSettings.resolution)
            putString("colorSpace", newSettings.colorSpace)
            putString("bitrate", newSettings.bitrate)
            putBoolean("lensCorrection", newSettings.lensCorrection)
            putBoolean("reduceNoise", newSettings.reduceNoise)
            putBoolean("increaseSharpening", newSettings.increaseSharpening)
            putString("audioSource", newSettings.audioSource)
            putString("audioFormat", newSettings.audioFormat)
            putString("audioType", newSettings.audioType)
            putString("sampleRate", newSettings.sampleRate)
            putBoolean("showHistogram", newSettings.showHistogram)
            putBoolean("showStorageStatus", newSettings.showStorageStatus)
            putBoolean("showAudioStatus", newSettings.showAudioStatus)
            putBoolean("showBatteryStatus", newSettings.showBatteryStatus)
            putString("stabilization", newSettings.stabilization)
            putString("gridOption", newSettings.gridOption)
            putString("aspectRatio", newSettings.aspectRatio)
            putString("bitDepth", newSettings.bitDepth)
            putString("displayBrightnessMode", newSettings.displayBrightnessMode)
            putBoolean("autoDimPreview", newSettings.autoDimPreview)
            
            putString("activeLens", newSettings.activeLens)
            putString("displayTools", newSettings.displayTools)
            putBoolean("isFaceAfEnabled", newSettings.isFaceAfEnabled)
            putBoolean("hasAcceptedTesterNotice", newSettings.hasAcceptedTesterNotice)
            
            putFloat("zoomFrac", newSettings.zoomFrac)
            putFloat("fpsFrac", newSettings.fpsFrac)
            putFloat("shtFrac", newSettings.shtFrac)
            putFloat("focFrac", newSettings.focFrac)
            putFloat("isoFrac", newSettings.isoFrac)
            putFloat("wbFrac", newSettings.wbFrac)
            putFloat("evFrac", newSettings.evFrac)
            putFloat("tintFrac", newSettings.tintFrac)
            
            putBoolean("isIsoLocked", newSettings.isIsoLocked)
            putBoolean("isShtLocked", newSettings.isShtLocked)
            putBoolean("isFocLocked", newSettings.isFocLocked)
            putBoolean("isWbLocked", newSettings.isWbLocked)
            putBoolean("isEvLocked", newSettings.isEvLocked)
            putBoolean("isTintLocked", newSettings.isTintLocked)
            
            apply()
        }
    }
}
