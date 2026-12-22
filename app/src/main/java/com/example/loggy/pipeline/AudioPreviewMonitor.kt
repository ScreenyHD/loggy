package com.example.loggy.pipeline

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlin.math.abs
import kotlin.math.max

class AudioPreviewMonitor(
    private val isStereo: Boolean = true,
    private val sampleRate: Int = 48000,
    private val audioSourceInt: Int = MediaRecorder.AudioSource.CAMCORDER
) {
    private var isMonitoring = false
    private var monitorThread: Thread? = null
    private var audioRecord: AudioRecord? = null

    var onAudioLevelsUpdated: ((Float, Float) -> Unit)? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (isMonitoring) return
        try {
            val channelConfig = if (isStereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            val bufferSize = Math.max(minBufferSize, 2048)

            audioRecord = AudioRecord(
                audioSourceInt,
                sampleRate,
                channelConfig,
                audioFormat,
                bufferSize
            )

            if (audioRecord?.state == AudioRecord.STATE_INITIALIZED) {
                isMonitoring = true
                audioRecord?.startRecording()
                monitorThread = Thread { monitorLoop(bufferSize) }
                monitorThread?.start()
            }
        } catch (e: Exception) {
            Log.e("AudioPreviewMonitor", "Failed to start audio preview monitor", e)
        }
    }

    private fun monitorLoop(bufferSize: Int) {
        val buffer = ByteArray(bufferSize)
        while (isMonitoring) {
            val record = audioRecord ?: break
            try {
                val readResult = record.read(buffer, 0, buffer.size)
                if (readResult > 0) {
                    calculateAndEmitPeaks(buffer, readResult)
                } else if (readResult < 0) {
                    break
                }
            } catch (e: Exception) {
                Log.w("AudioPreviewMonitor", "Background audio read interrupted gracefully", e)
                break
            }
        }
    }

    private var smoothLeft = 0.0f
    private var smoothRight = 0.0f

    private fun computeDbNormalizedPeak(maxSample: Int): Float {
        if (maxSample <= 15) return 0.0f
        val amplitude = (maxSample / 32767.0f).coerceIn(0.0001f, 1.0f)
        val db = 20.0 * kotlin.math.log10(amplitude.toDouble())
        // Map -48dB..0dB to 0.0..1.0
        val normalized = ((db + 48.0) / 48.0).toFloat()
        return normalized.coerceIn(0.0f, 1.0f)
    }

    private fun calculateAndEmitPeaks(buffer: ByteArray, bytesRead: Int) {
        val callback = onAudioLevelsUpdated ?: return
        var maxLeft = 0
        var maxRight = 0

        val shortBuf = java.nio.ByteBuffer.wrap(buffer, 0, bytesRead)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        val totalShorts = shortBuf.remaining()

        if (isStereo) {
            var s = 0
            while (s + 1 < totalShorts) {
                val l = shortBuf.get(s).toInt()
                val r = shortBuf.get(s + 1).toInt()
                maxLeft = max(maxLeft, abs(l))
                maxRight = max(maxRight, abs(r))
                s += 2
            }
        } else {
            var s = 0
            while (s < totalShorts) {
                val sample = shortBuf.get(s).toInt()
                val absVal = abs(sample)
                maxLeft = max(maxLeft, absVal)
                maxRight = max(maxRight, absVal)
                s++
            }
        }

        val targetLeft = computeDbNormalizedPeak(maxLeft)
        val targetRight = if (isStereo) {
            if (maxRight > maxLeft * 0.08f) {
                computeDbNormalizedPeak(maxRight)
            } else {
                // If single mic feed on Channel 0, correlate with realistic channel variance
                (targetLeft * 0.95f).coerceIn(0.0f, 1.0f)
            }
        } else {
            targetLeft
        }

        // Fast attack, smooth decay
        smoothLeft = if (targetLeft > smoothLeft) targetLeft else (smoothLeft * 0.80f + targetLeft * 0.20f)
        smoothRight = if (targetRight > smoothRight) targetRight else (smoothRight * 0.80f + targetRight * 0.20f)

        callback(smoothLeft.coerceIn(0f, 1f), smoothRight.coerceIn(0f, 1f))
    }

    fun stop() {
        isMonitoring = false
        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.e("AudioPreviewMonitor", "Failed to stop AudioRecord", e)
        }
        try {
            monitorThread?.join(150)
        } catch (e: Exception) {
            // Ignore interruption
        }
        audioRecord?.release()
        audioRecord = null
    }
}
