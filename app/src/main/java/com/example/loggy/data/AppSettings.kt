package com.example.loggy.data

import android.media.MediaRecorder

data class AppSettings(
    val codec: String = "H.265",
    val resolution: String = "4K",
    val colorSpace: String = "LOG-C",
    val bitrate: String = "Cinema (100M)",
    val lensCorrection: Boolean = false,
    val reduceNoise: Boolean = false,
    val increaseSharpening: Boolean = false,
    val audioSource: String = "Internal Mic",
    val audioFormat: String = "AAC",
    val audioType: String = "Stereo",
    val sampleRate: String = "48 kHz",
    val showHistogram: Boolean = true,
    val showStorageStatus: Boolean = true,
    val showAudioStatus: Boolean = true,
    val showBatteryStatus: Boolean = true,
    val stabilization: String = "Off",
    val gridOption: String = "Off",
    val aspectRatio: String = "16:9",
    val bitDepth: String = "10-bit",
    val displayBrightnessMode: String = "Device Default", // "Device Default" or "Increased"
    val autoDimPreview: Boolean = false,
    
    // UI selections
    val activeLens: String = "WIDE",
    val displayTools: String = "icon:Close",
    val isFaceAfEnabled: Boolean = false,
    val hasAcceptedTesterNotice: Boolean = false,
    
    // Parameter fractions
    val zoomFrac: Float = 0.00f,
    val fpsFrac: Float = 0.00f,
    val shtFrac: Float = 0.01f,
    val focFrac: Float = 0.00f,
    val isoFrac: Float = 0.11f,
    val wbFrac: Float = 0.45f,
    val evFrac: Float = 0.50f,
    val tintFrac: Float = 0.50f,
    
    // Parameter locks
    val isIsoLocked: Boolean = false,
    val isShtLocked: Boolean = false,
    val isFocLocked: Boolean = false,
    val isWbLocked: Boolean = false,
    val isEvLocked: Boolean = false,
    val isTintLocked: Boolean = false
) {
    val bitrateBps: Int
        get() = when (bitrate) {
            "Standard" -> 30_000_000
            "Broadcast (50M)" -> 50_000_000
            "Cinema (100M)" -> 100_000_000
            "Max (150M)" -> 150_000_000
            else -> 100_000_000
        }

    val isStereoAudio: Boolean
        get() = audioType == "Stereo"

    val sampleRateHz: Int
        get() = when (sampleRate) {
            "44.1 kHz" -> 44100
            "96 kHz" -> 96000
            else -> 48000
        }

    val audioSourceInt: Int
        get() = when (audioSource) {
            "External USB" -> MediaRecorder.AudioSource.MIC
            "Bluetooth" -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            else -> MediaRecorder.AudioSource.CAMCORDER
        }
}
