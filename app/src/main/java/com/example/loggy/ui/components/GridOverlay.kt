package com.example.loggy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.example.loggy.theme.CinePrimary
import com.example.loggy.theme.CineSecondaryFixed

@Composable
fun GridOverlay(
    gridOptions: Set<String>,
    aspectRatio: String = "16:9",
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val currentRatio = w / h

            val targetRatio = when (aspectRatio) {
                "2:1" -> 2.0f
                "2.35:1" -> 2.35f
                "2.66:1" -> 2.66f
                "4:3" -> 4f / 3f
                else -> 1.7777778f // 16:9
            }

            var cropLeft = 0f
            var cropTop = 0f
            var cropRight = w
            var cropBottom = h

            if (targetRatio > currentRatio) {
                // Top & bottom letterbox bars
                val targetH = w / targetRatio
                val barH = (h - targetH) / 2f
                if (barH > 0) {
                    cropTop = barH
                    cropBottom = h - barH
                    drawRect(Color(0xCC000000), topLeft = Offset(0f, 0f), size = Size(w, barH))
                    drawRect(Color(0xCC000000), topLeft = Offset(0f, h - barH), size = Size(w, barH))
                    drawLine(Color(0x88FFFFFF), Offset(0f, barH), Offset(w, barH), 1f)
                    drawLine(Color(0x88FFFFFF), Offset(0f, h - barH), Offset(w, h - barH), 1f)
                }
            } else if (targetRatio < currentRatio) {
                // Left & right pillarbox bars
                val targetW = h * targetRatio
                val barW = (w - targetW) / 2f
                if (barW > 0) {
                    cropLeft = barW
                    cropRight = w - barW
                    drawRect(Color(0xCC000000), topLeft = Offset(0f, 0f), size = Size(barW, h))
                    drawRect(Color(0xCC000000), topLeft = Offset(w - barW, 0f), size = Size(barW, h))
                    drawLine(Color(0x88FFFFFF), Offset(barW, 0f), Offset(barW, h), 1f)
                    drawLine(Color(0x88FFFFFF), Offset(w - barW, 0f), Offset(w - barW, h), 1f)
                }
            }

            val activeW = cropRight - cropLeft
            val activeH = cropBottom - cropTop
            val lineColor = Color(0x44FFFFFF)

            for (opt in gridOptions) {
                when {
                    opt.contains("Grid3x3") || opt.contains("3X3") || opt.contains("3x3") -> {
                        // 3x3 Rule of thirds bounded by crop rect
                        val y1 = cropTop + activeH * 0.333f
                        val y2 = cropTop + activeH * 0.666f
                        val x1 = cropLeft + activeW * 0.333f
                        val x2 = cropLeft + activeW * 0.666f

                        drawLine(lineColor, Offset(cropLeft, y1), Offset(cropRight, y1), 1f)
                        drawLine(lineColor, Offset(cropLeft, y2), Offset(cropRight, y2), 1f)
                        drawLine(lineColor, Offset(x1, cropTop), Offset(x1, cropBottom), 1f)
                        drawLine(lineColor, Offset(x2, cropTop), Offset(x2, cropBottom), 1f)
                    }
                    opt.contains("Crop") || opt.contains("GOLDEN") -> {
                        // Golden Ratio (0.382 & 0.618) bounded by crop rect
                        val y1 = cropTop + activeH * 0.382f
                        val y2 = cropTop + activeH * 0.618f
                        val x1 = cropLeft + activeW * 0.382f
                        val x2 = cropLeft + activeW * 0.618f

                        drawLine(lineColor, Offset(cropLeft, y1), Offset(cropRight, y1), 1f)
                        drawLine(lineColor, Offset(cropLeft, y2), Offset(cropRight, y2), 1f)
                        drawLine(lineColor, Offset(x1, cropTop), Offset(x1, cropBottom), 1f)
                        drawLine(lineColor, Offset(x2, cropTop), Offset(x2, cropBottom), 1f)
                    }
                    opt.contains("Details") || opt.contains("TRI") -> {
                        // Diagonals bounded by crop rect
                        drawLine(lineColor, Offset(cropLeft, cropTop), Offset(cropRight, cropBottom), 1f)
                        drawLine(lineColor, Offset(cropLeft, cropBottom), Offset(cropRight, cropTop), 1f)
                    }
                    opt.contains("Add") || opt.contains("CROSS") -> {
                        // Center Crosshair target
                        val cx = cropLeft + activeW / 2f
                        val cy = cropTop + activeH / 2f
                        val len = 24f
                        drawLine(CinePrimary, Offset(cx - len, cy), Offset(cx + len, cy), 1.5f)
                        drawLine(CinePrimary, Offset(cx, cy - len), Offset(cx, cy + len), 1.5f)
                        drawCircle(CinePrimary, radius = 4f, center = Offset(cx, cy))
                    }
                    opt.contains("CenterFocusStrong") || opt.contains("FOCUS") -> {
                        // Focus Target Area Box
                        val cx = cropLeft + activeW / 2f
                        val cy = cropTop + activeH / 2f
                        val boxSize = 60f
                        val halfB = boxSize / 2f

                        // Draw corner brackets
                        val bracketLen = 14f
                        val strokeW = 2f

                        // Top-Left
                        drawLine(CineSecondaryFixed, Offset(cx - halfB, cy - halfB), Offset(cx - halfB + bracketLen, cy - halfB), strokeW)
                        drawLine(CineSecondaryFixed, Offset(cx - halfB, cy - halfB), Offset(cx - halfB, cy - halfB + bracketLen), strokeW)

                        // Top-Right
                        drawLine(CineSecondaryFixed, Offset(cx + halfB, cy - halfB), Offset(cx + halfB - bracketLen, cy - halfB), strokeW)
                        drawLine(CineSecondaryFixed, Offset(cx + halfB, cy - halfB), Offset(cx + halfB, cy - halfB + bracketLen), strokeW)

                        // Bottom-Left
                        drawLine(CineSecondaryFixed, Offset(cx - halfB, cy + halfB), Offset(cx - halfB + bracketLen, cy + halfB), strokeW)
                        drawLine(CineSecondaryFixed, Offset(cx - halfB, cy + halfB), Offset(cx - halfB, cy + halfB - bracketLen), strokeW)

                        // Bottom-Right
                        drawLine(CineSecondaryFixed, Offset(cx + halfB, cy + halfB), Offset(cx + halfB - bracketLen, cy + halfB), strokeW)
                        drawLine(CineSecondaryFixed, Offset(cx + halfB, cy + halfB), Offset(cx + halfB, cy + halfB - bracketLen), strokeW)
                    }
                }
            }
        }
    }
}
