package com.example.loggy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.loggy.theme.*

@Composable
fun CineBottomBar(
    storagePercent: Float,
    remainingTimeText: String = "",
    isRecording: Boolean,
    leftAudioPeak: Float = 0.0f,
    rightAudioPeak: Float = 0.0f,
    isStereo: Boolean = true,
    histogramBins: List<Float> = emptyList(),
    showHistogram: Boolean = true,
    showStorage: Boolean = true,
    showAudio: Boolean = true,
    cpuTempText: String? = null,
    cpuTempColor: Color = CineSecondaryFixed,
    batteryTempText: String? = null,
    batteryTempColor: Color = CineSecondaryFixed,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // ── LEFT: Live Storage Status + Duration ──────────────────────────────
        if (showStorage) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "STORAGE",
                            color = CineOutline,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "${(storagePercent * 100).toInt()}% USED",
                            color = if (storagePercent > 0.90f) Color(0xFFFF5252) else CineOnSurface,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF1E1E1E))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(storagePercent.coerceIn(0f, 1f))
                                .background(if (storagePercent > 0.90f) Color(0xFFFF5252) else CinePrimary)
                        )
                    }
                }

                if (remainingTimeText.isNotEmpty()) {
                    Text(
                        text = "[$remainingTimeText]",
                        color = CineSecondaryFixed,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.width(1.dp))
        }

        // ── CENTER-LEFT: Device Thermal Status (CPU/GPU & Battery) ────────────
        if (cpuTempText != null || batteryTempText != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (cpuTempText != null) {
                    ThermalIndicator(
                        icon = Icons.Default.Memory,
                        text = cpuTempText,
                        color = cpuTempColor
                    )
                }

                if (batteryTempText != null) {
                    ThermalIndicator(
                        icon = Icons.Default.BatteryChargingFull,
                        text = batteryTempText,
                        color = batteryTempColor
                    )
                }
            }
        }

        // ── CENTER: Real OpenGL RGB Histogram Curves ─────────────────────────
        if (showHistogram) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF0A0A0A))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 2.dp)) {
                    val width = size.width
                    val height = size.height
                    if (height > 1f && width > 1f) {
                        val BINS = 32
                        val hasValidBins = histogramBins.size >= 96
                        val rBins = if (hasValidBins) histogramBins.subList(0, 32) else null
                        val gBins = if (hasValidBins) histogramBins.subList(32, 64) else null
                        val bBins = if (hasValidBins) histogramBins.subList(64, 96) else null

                        // Subtle bottom baseline
                        drawLine(
                            color = Color(0x22FFFFFF),
                            start = Offset(0f, height - 1f),
                            end = Offset(width, height - 1f),
                            strokeWidth = 1f
                        )

                        fun buildCurve(bins: List<Float>?): Pair<Path, Path> {
                            val strokePath = Path()
                            val fillPath = Path()
                            val n = BINS
                            val points = Array(n) { i ->
                                val x = i * (width / (n - 1).toFloat())
                                val v = bins?.getOrNull(i)?.coerceIn(0f, 1f) ?: 0.05f
                                val y = height - (v * (height - 4f)) - 2f
                                Offset(x, y)
                            }

                            strokePath.moveTo(points[0].x, points[0].y)
                            fillPath.moveTo(0f, height)
                            fillPath.lineTo(points[0].x, points[0].y)

                            for (i in 0 until n - 1) {
                                val p0 = points[maxOf(0, i - 1)]
                                val p1 = points[i]
                                val p2 = points[i + 1]
                                val p3 = points[minOf(n - 1, i + 2)]

                                val cp1x = p1.x + (p2.x - p0.x) / 6f
                                val cp1y = (p1.y + (p2.y - p0.y) / 6f).coerceIn(1f, height)
                                val cp2x = p2.x - (p3.x - p1.x) / 6f
                                val cp2y = (p2.y - (p3.y - p1.y) / 6f).coerceIn(1f, height)

                                strokePath.cubicTo(cp1x, cp1y, cp2x, cp2y, p2.x, p2.y)
                                fillPath.cubicTo(cp1x, cp1y, cp2x, cp2y, p2.x, p2.y)
                            }

                            fillPath.lineTo(width, height)
                            fillPath.close()
                            return Pair(strokePath, fillPath)
                        }

                        // RGB channels configured to match reference image: Red, Green, Blue
                        val channels = listOf(
                            Triple(rBins, Color(0xFFFF3B30), Color(0xFFFF453A)),
                            Triple(gBins, Color(0xFF30D158), Color(0xFF32D74B)),
                            Triple(bBins, Color(0xFF0A84FF), Color(0xFF00A3FF))
                        )

                        // 1. Draw Translucent Area Fills with Additive Blending (overlapping areas form yellow/cyan/white)
                        for ((bins, baseColor, _) in channels) {
                            val (_, fillPath) = buildCurve(bins)
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        baseColor.copy(alpha = 0.38f),
                                        baseColor.copy(alpha = 0.18f),
                                        baseColor.copy(alpha = 0.02f)
                                    ),
                                    startY = 0f,
                                    endY = height
                                ),
                                blendMode = BlendMode.Plus
                            )
                        }

                        // 2. Draw Sharp Anti-Aliased Contour Strokes on Top
                        for ((bins, _, strokeColor) in channels) {
                            val (strokePath, _) = buildCurve(bins)
                            drawPath(
                                path = strokePath,
                                color = strokeColor,
                                style = Stroke(
                                    width = 1.3f.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }
                }
            }
        }

        // ── RIGHT: Dual L/R Peak Audio Level VU Meter ────────────────────────
        if (showAudio) {
            Column(
                modifier = Modifier
                    .width(115.dp)
                    .wrapContentHeight()
                    .padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalAlignment = Alignment.End
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isStereo) "AUDIO ST" else "AUDIO MN",
                        color = CineOutline,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.5.sp,
                        lineHeight = 8.sp,
                        style = LocalTextStyle.current.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                    Text(
                        text = "-12  0dB",
                        color = CineOutline.copy(alpha = 0.5f),
                        fontSize = 6.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 7.sp,
                        style = LocalTextStyle.current.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }

                AudioChannelRow(label = "L", peak = leftAudioPeak)
                if (isStereo) {
                    AudioChannelRow(label = "R", peak = rightAudioPeak)
                }
            }
        } else {
            Spacer(modifier = Modifier.width(1.dp))
        }
    }
}

@Composable
private fun AudioChannelRow(label: String, peak: Float) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
    ) {
        Text(
            text = label,
            color = CineOutline,
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            lineHeight = 8.sp,
            style = LocalTextStyle.current.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .height(4.dp),
            horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            val totalSegments = 14
            val activeSegments = (peak.coerceIn(0f, 1f) * totalSegments).toInt()
            for (i in 0 until totalSegments) {
                val segmentColor = when {
                    i >= 12 -> Color(0xFFFF5252) // 0dB Clip Red
                    i >= 9  -> Color(0xFFFFD54F) // -12dB to -3dB Warning Amber
                    else    -> CineSecondaryFixed // Safe Clean Green
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(0.5.dp))
                        .background(if (i < activeSegments) segmentColor else Color(0x22FFFFFF))
                )
            }
        }
    }
}

@Composable
private fun ThermalIndicator(
    icon: ImageVector,
    text: String,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFF141414))
            .border(0.5.dp, Color(0x33FFFFFF), RoundedCornerShape(3.dp))
            .padding(horizontal = 4.dp, vertical = 3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = text,
            color = color,
            fontSize = 7.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            lineHeight = 8.sp,
            style = LocalTextStyle.current.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )
    }
}
