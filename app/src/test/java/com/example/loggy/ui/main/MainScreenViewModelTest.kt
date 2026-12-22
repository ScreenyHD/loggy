package com.example.loggy.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test
    fun defaultSettings_hasCorrectBitrate() {
        val settings = AppSettings()
        assertEquals(100_000_000, settings.bitrateBps)
        assertTrue(settings.isStereoAudio)
        assertEquals(48000, settings.sampleRateHz)
    }

    @Test
    fun customBitrate_calculatesCorrectBps() {
        val settingsStandard = AppSettings(bitrate = "Standard")
        assertEquals(30_000_000, settingsStandard.bitrateBps)

        val settingsBroadcast = AppSettings(bitrate = "Broadcast (50M)")
        assertEquals(50_000_000, settingsBroadcast.bitrateBps)

        val settingsMax = AppSettings(bitrate = "Max (150M)")
        assertEquals(150_000_000, settingsMax.bitrateBps)
    }

    @Test
    fun sampleRate_calculatesCorrectHz() {
        val settings44 = AppSettings(sampleRate = "44.1 kHz")
        assertEquals(44100, settings44.sampleRateHz)

        val settings96 = AppSettings(sampleRate = "96 kHz")
        assertEquals(96000, settings96.sampleRateHz)
    }
}

