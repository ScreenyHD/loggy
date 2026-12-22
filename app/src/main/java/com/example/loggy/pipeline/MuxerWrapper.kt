package com.example.loggy.pipeline

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.FileDescriptor
import java.nio.ByteBuffer

class MuxerWrapper(fd: FileDescriptor, private val expectedTrackCount: Int) {
    private var muxer: MediaMuxer? = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var startedCount = 0
    private var isStarted = false

    private data class QueuedSample(
        val trackIndex: Int,
        val byteBuf: ByteBuffer,
        val bufferInfo: MediaCodec.BufferInfo
    )

    private val queuedSamples = java.util.ArrayList<QueuedSample>()

    @Synchronized
    fun addTrack(format: MediaFormat): Int {
        val currentMuxer = muxer ?: throw RuntimeException("Muxer is released")
        if (isStarted) {
            Log.w("MuxerWrapper", "Muxer already started when adding track")
            return -1
        }
        val trackIndex = currentMuxer.addTrack(format)
        startedCount++
        if (startedCount == expectedTrackCount) {
            try {
                currentMuxer.start()
                isStarted = true
                
                // Flush all queued samples (including initial IDR keyframes and headers)
                for (sample in queuedSamples) {
                    try {
                        currentMuxer.writeSampleData(sample.trackIndex, sample.byteBuf, sample.bufferInfo)
                    } catch (e: Exception) {
                        Log.e("MuxerWrapper", "Error flushing queued sample to track ${sample.trackIndex}", e)
                    }
                }
            } catch (e: Exception) {
                Log.e("MuxerWrapper", "Failed to start MediaMuxer", e)
            } finally {
                queuedSamples.clear()
            }
        }
        return trackIndex
    }

    @Synchronized
    fun writeSampleData(trackIndex: Int, byteBuf: ByteBuffer, bufferInfo: MediaCodec.BufferInfo) {
        val currentMuxer = muxer ?: return
        if (trackIndex < 0) return

        if (isStarted) {
            try {
                currentMuxer.writeSampleData(trackIndex, byteBuf, bufferInfo)
            } catch (e: Exception) {
                Log.e("MuxerWrapper", "Error writing sample data to track $trackIndex", e)
            }
        } else {
            // Buffer samples in memory so initial IDR frames and parameter sets are never dropped
            if (bufferInfo.size > 0) {
                try {
                    val directBuf = ByteBuffer.allocateDirect(bufferInfo.size)
                    val originalPos = byteBuf.position()
                    byteBuf.position(bufferInfo.offset)
                    val origLimit = byteBuf.limit()
                    byteBuf.limit(bufferInfo.offset + bufferInfo.size)
                    directBuf.put(byteBuf)
                    byteBuf.position(originalPos)
                    byteBuf.limit(origLimit)
                    directBuf.flip()

                    val copyInfo = MediaCodec.BufferInfo().apply {
                        set(0, bufferInfo.size, bufferInfo.presentationTimeUs, bufferInfo.flags)
                    }
                    queuedSamples.add(QueuedSample(trackIndex, directBuf, copyInfo))
                } catch (e: Exception) {
                    Log.e("MuxerWrapper", "Error queueing pre-start sample for track $trackIndex", e)
                }
            }
        }
    }

    @Synchronized
    fun isStarted(): Boolean = isStarted

    @Synchronized
    fun stop() {
        startedCount--
        if (startedCount <= 0) {
            queuedSamples.clear()
            if (isStarted) {
                try {
                    muxer?.stop()
                } catch (e: Exception) {
                    Log.e("MuxerWrapper", "Error stopping MediaMuxer", e)
                } finally {
                    try {
                        muxer?.release()
                    } catch (e: Exception) {
                        Log.e("MuxerWrapper", "Error releasing MediaMuxer", e)
                    }
                    muxer = null
                    isStarted = false
                }
            } else {
                try {
                    muxer?.release()
                } catch (e: Exception) {
                    Log.e("MuxerWrapper", "Error releasing non-started MediaMuxer", e)
                }
                muxer = null
            }
        }
    }
}
