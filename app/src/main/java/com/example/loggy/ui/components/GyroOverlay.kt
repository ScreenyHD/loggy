package com.example.loggy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.loggy.theme.CinePrimary
import com.example.loggy.theme.CineSecondaryFixed
import kotlin.math.abs

@Composable
fun GyroOverlay(
    pitch: Float,
    roll: Float,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f

            // Pitch offset (pixels)
            val pitchOffset = (pitch * 3f).coerceIn(-100f, 100f)
            val isLevel = abs(roll) < 1.0f && abs(pitch) < 1.0f

            val levelColor = if (isLevel) CineSecondaryFixed else CinePrimary.copy(alpha = 0.85f)

            // Rotate canvas by negative roll angle for horizon behavior
            rotate(-roll, pivot = Offset(cx, cy)) {
                // Horizon center line
                drawLine(
                    color = levelColor,
                    start = Offset(cx - 120f, cy + pitchOffset),
                    end = Offset(cx - 30f, cy + pitchOffset),
                    strokeWidth = 2.5f
                )

                drawLine(
                    color = levelColor,
                    start = Offset(cx + 30f, cy + pitchOffset),
                    end = Offset(cx + 120f, cy + pitchOffset),
                    strokeWidth = 2.5f
                )

                // Pitch notch marks
                drawLine(
                    color = levelColor.copy(alpha = 0.5f),
                    start = Offset(cx - 40f, cy + pitchOffset - 30f),
                    end = Offset(cx + 40f, cy + pitchOffset - 30f),
                    strokeWidth = 1.5f
                )
                drawLine(
                    color = levelColor.copy(alpha = 0.5f),
                    start = Offset(cx - 40f, cy + pitchOffset + 30f),
                    end = Offset(cx + 40f, cy + pitchOffset + 30f),
                    strokeWidth = 1.5f
                )
            }

            // Fixed center reference dot
            drawCircle(
                color = levelColor,
                radius = 3f,
                center = Offset(cx, cy)
            )
        }

        // Degree label display
        Text(
            text = String.format("%+.1f°", roll),
            color = if (abs(roll) < 1.0f) CineSecondaryFixed else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.Center)
        )
    }
}
