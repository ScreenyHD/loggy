package com.example.loggy.pipeline

object NativeMuxer {
    init {
        System.loadLibrary("loggy")
    }

    external fun startMuxer()
    external fun stopMuxer()
    external fun enqueuePacket(data: ByteArray, pts: Long, isKeyFrame: Boolean)
}
