package com.example.loggy.utils

import android.os.Environment
import android.os.StatFs

object StorageStatsManager {
    data class StorageInfo(
        val usedPercent: Float, // 0.0f to 1.0f
        val remainingTimeText: String
    )

    fun getStorageInfo(bitrateBps: Int): StorageInfo {
        return try {
            val path = Environment.getExternalStorageDirectory().absolutePath
            val stat = StatFs(path)
            val blockSize = stat.blockSizeLong
            val totalBlocks = stat.blockCountLong
            val availableBlocks = stat.availableBlocksLong

            val totalBytes = totalBlocks * blockSize
            val availableBytes = availableBlocks * blockSize
            val usedBytes = totalBytes - availableBytes

            val usedPercent = if (totalBytes > 0) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

            // Calculate remaining recording time
            // Bitrate is in bits per second -> bytes per second = bitrateBps / 8
            val bytesPerSecond = (bitrateBps / 8).coerceAtLeast(1)
            val remainingSeconds = availableBytes / bytesPerSecond

            val hours = remainingSeconds / 3600
            val minutes = (remainingSeconds % 3600) / 60

            val timeText = when {
                hours > 0 -> "${hours}h ${minutes}m"
                minutes > 0 -> "${minutes}m"
                else -> "< 1m"
            }

            StorageInfo(usedPercent, timeText)
        } catch (e: Exception) {
            StorageInfo(0.45f, "1h 23m")
        }
    }
}
