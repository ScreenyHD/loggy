package com.example.loggy.pipeline

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer

class VideoEncoderCore(
    width: Int,
    height: Int,
    bitRate: Int,
    private val muxerWrapper: MuxerWrapper,
    codecType: String = "H.265",
    bitDepth: String = "10-bit",
    fps: Int = 30
) {
    val inputSurface: Surface
    private val encoder: MediaCodec
    private var trackIndex = -1
    private val bufferInfo = MediaCodec.BufferInfo()

    init {
        val mimeType = if (codecType == "H.264") MediaFormat.MIMETYPE_VIDEO_AVC else MediaFormat.MIMETYPE_VIDEO_HEVC
        val format = MediaFormat.createVideoFormat(mimeType, width, height)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(15, 120))
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)

        val selectedEncoder: MediaCodec
        val selectedSurface: Surface

        if (codecType == "H.265") {
            var tempEncoder: MediaCodec? = null
            var tempSurface: Surface? = null
            
            if (bitDepth == "10-bit") {
                try {
                    // 10-bit HEVC Main10 with BT.2020 and HLG Transfer
                    format.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                        format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                        format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_HLG)
                        format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                    }
                    tempEncoder = MediaCodec.createEncoderByType(mimeType)
                    tempEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    tempSurface = tempEncoder.createInputSurface()
                    tempEncoder.start()
                } catch (e: Exception) {
                    Log.w("VideoEncoderCore", "10-bit HEVC encoder failed, falling back to 8-bit Main profile", e)
                    tempEncoder?.release()
                    tempEncoder = null
                }
            }
            
            if (tempEncoder == null) {
                format.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                    format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                    format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                }
                tempEncoder = MediaCodec.createEncoderByType(mimeType)
                tempEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                tempSurface = tempEncoder.createInputSurface()
                tempEncoder.start()
            }
            selectedEncoder = tempEncoder!!
            selectedSurface = tempSurface!!
        } else {
            // H.264 AVC
            format.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            }
            selectedEncoder = MediaCodec.createEncoderByType(mimeType)
            selectedEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            selectedSurface = selectedEncoder.createInputSurface()
            selectedEncoder.start()
        }

        encoder = selectedEncoder
        inputSurface = selectedSurface
        trackIndex = -1
    }

    fun drainEncoder(endOfStream: Boolean) {
        if (endOfStream) {
            try {
                encoder.signalEndOfInputStream()
            } catch (e: Exception) {
                Log.e("VideoEncoderCore", "Failed to signal end of stream", e)
            }
        }

        while (true) {
            val encoderStatus = encoder.dequeueOutputBuffer(bufferInfo, 10000)
            if (encoderStatus == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break else continue
            } else if (encoderStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (trackIndex >= 0) Log.w("VideoEncoderCore", "Video format changed twice")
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
        try {
            drainEncoder(true)
        } catch (e: Exception) {
            Log.e("VideoEncoderCore", "Error draining encoder on release", e)
        }
        try {
            encoder.stop()
        } catch (e: Exception) {
            Log.e("VideoEncoderCore", "Failed to stop encoder", e)
        }
        encoder.release()
        muxerWrapper.stop()
    }
}
