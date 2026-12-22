package com.example.loggy.pipeline

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.util.Log
import kotlin.math.abs
import kotlin.math.max

class AudioEncoderCore(
    private val muxerWrapper: MuxerWrapper,
    audioSource: Int = MediaRecorder.AudioSource.CAMCORDER,
    sampleRate: Int = 48000,
    bitRate: Int = 320000,
    val isStereo: Boolean = true
) {
    private val encoder: MediaCodec
    private var trackIndex = -1
    private val bufferInfo = MediaCodec.BufferInfo()
    private var isRecording = false
    private var audioThread: Thread? = null

    @SuppressLint("MissingPermission")
    private val audioRecord: AudioRecord
    private val bufferSize: Int
    private val sampleRate: Int

    var onAudioLevelsUpdated: ((Float, Float) -> Unit)? = null

    init {
        this.sampleRate = sampleRate
        val channelConfig = if (isStereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        bufferSize = Math.max(minBufferSize, 4096)

        audioRecord = AudioRecord(
            audioSource,
            sampleRate,
            channelConfig,
            audioFormat,
            bufferSize
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            throw RuntimeException("AudioRecord failed to initialize")
        }

        val channels = if (isStereo) 2 else 1
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufferSize)

        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
    }

    fun start() {
        isRecording = true
        audioRecord.startRecording()
        audioThread = Thread {
            audioLoop()
        }
        audioThread?.start()
    }

    private fun audioLoop() {
        val buffer = ByteArray(bufferSize)
        var totalBytesRead = 0L
        val bytesPerFrame = if (isStereo) 4 else 2

        while (isRecording) {
            val readResult = audioRecord.read(buffer, 0, buffer.size)
            if (readResult > 0) {
                calculateAndEmitPeaks(buffer, readResult)

                val pts = (totalBytesRead * 1000000L) / (sampleRate * bytesPerFrame)
                totalBytesRead += readResult

                val inputBufferIndex = encoder.dequeueInputBuffer(10000)
                if (inputBufferIndex >= 0) {
                    val inputBuffer = encoder.getInputBuffer(inputBufferIndex)
                    inputBuffer?.clear()
                    inputBuffer?.put(buffer, 0, readResult)
                    encoder.queueInputBuffer(inputBufferIndex, 0, readResult, pts, 0)
                }

                drainEncoder(false)
            }
        }
        
        val inputBufferIndex = encoder.dequeueInputBuffer(10000)
        if (inputBufferIndex >= 0) {
            val finalPts = (totalBytesRead * 1000000L) / (sampleRate * bytesPerFrame)
            encoder.queueInputBuffer(inputBufferIndex, 0, 0, finalPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        drainEncoder(true)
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

    private fun drainEncoder(endOfStream: Boolean) {
        while (true) {
            val encoderStatus = encoder.dequeueOutputBuffer(bufferInfo, 10000)
            if (encoderStatus == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break else continue
            } else if (encoderStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (trackIndex >= 0) Log.w("AudioEncoderCore", "Audio format changed twice")
                else {
                    val newFormat = encoder.outputFormat
                    trackIndex = muxerWrapper.addTrack(newFormat)
                }
            } else if (encoderStatus >= 0) {
                val encodedData = encoder.getOutputBuffer(encoderStatus)
                    ?: throw RuntimeException("encoderOutputBuffer $encoderStatus was null")
                
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    bufferInfo.size = 0
                }

                if (bufferInfo.size != 0) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxerWrapper.writeSampleData(trackIndex, encodedData, bufferInfo)
                }

                encoder.releaseOutputBuffer(encoderStatus, false)
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    break
                }
            }
        }
    }

    fun release() {
        isRecording = false
        try {
            audioRecord.stop()
        } catch (e: Exception) {
            Log.e("AudioEncoderCore", "Failed to stop AudioRecord", e)
        }
        audioThread?.join(500)
        audioRecord.release()
        
        try {
            encoder.stop()
        } catch (e: Exception) {
            Log.e("AudioEncoderCore", "Failed to stop encoder", e)
        }
        encoder.release()
        
        muxerWrapper.stop()
    }
}
