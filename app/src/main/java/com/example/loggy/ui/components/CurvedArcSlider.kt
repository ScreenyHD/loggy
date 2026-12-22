package com.example.loggy.ui.components

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.loggy.theme.*
import kotlin.math.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon

/**
 * Curved arc slider for manual camera parameter control.
 *
 * LEFT side ")" arc  — for ZOOM, FPS, SHT, FOC
 * RIGHT side "(" arc — for ISO, WB, EV, Tint
 */
@Composable
fun CurvedArcSlider(
    paramName: String,
    displayValue: String,
    fraction: Float,
    isLeftSide: Boolean,
    isLocked: Boolean = false,
    onFractionChanged: (Float) -> Unit,
    onDragEnd: () -> Unit = {},
    onAutoTapped: () -> Unit = {},
    onLockTapped: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val currentOnFractionChanged by rememberUpdatedState(onFractionChanged)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnAutoTapped by rememberUpdatedState(onAutoTapped)
    val currentOnLockTapped by rememberUpdatedState(onLockTapped)

    val textMeasurer = rememberTextMeasurer()
    val context = LocalContext.current

    // Arc constants
    val canvasW = 160.dp
    val canvasH = 260.dp
    val radiusDp = 120.dp

    val arcStart = if (isLeftSide) 300f else 120f
    val arcSweep = 120f

    val halfArcFraction = sin(Math.toRadians(60.0)).toFloat()
    var previousTickFraction by remember { mutableFloatStateOf(fraction) }
    
    val paramNameUpper = paramName.uppercase()

    fun hapticTick(intensity: Int = 15, duration: Long = 3L, isHeavy: Boolean = false) {
        val vib = context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
        vib?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isHeavy) {
                it.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                it.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                it.vibrate(VibrationEffect.createOneShot(duration, intensity)) 
            } else {
                @Suppress("DEPRECATION") it.vibrate(duration)
            }
        }
    }

    var previousDisplayValue by remember { mutableStateOf(displayValue) }
    LaunchedEffect(displayValue, paramName) {
        if (isLocked && displayValue != previousDisplayValue && previousDisplayValue.isNotEmpty()) {
            val isHeavy = when (paramNameUpper) {
                "LENS" -> true
                "ISO" -> displayValue in listOf("100", "200", "400", "800", "1600", "3200", "6400")
                "WB" -> displayValue in listOf("3200K", "5600K")
                "EV" -> displayValue == "+0.0" || displayValue == "0.0"
                "TINT" -> displayValue == "0"
                else -> false
            }
            val hapticIntensity = if (isHeavy) 20 else if (paramNameUpper == "FOC" || paramNameUpper == "SHT") 5 else 10
            val hapticDuration = if (isHeavy) 3L else 1L
            hapticTick(intensity = hapticIntensity, duration = hapticDuration, isHeavy = isHeavy)
        }
        previousDisplayValue = displayValue
    }

    Box(modifier = modifier.size(canvasW, canvasH)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isLeftSide) {
                    val rPx     = radiusDp.toPx()
                    val cH      = size.height.toFloat()
                    val halfArc = rPx * halfArcFraction
                    val arcTopY = cH / 2f - halfArc
                    val arcBotY = cH / 2f + halfArc

                    detectDragGestures(
                        onDragStart = { offset ->
                            if (arcBotY > arcTopY) {
                                val dragY   = offset.y.coerceIn(arcTopY, arcBotY)
                                val clampedFrac = (1f - (dragY - arcTopY) / (arcBotY - arcTopY)).coerceIn(0f, 1f)
                                currentOnFractionChanged(clampedFrac)
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            if (arcBotY > arcTopY) {
                                val dragY   = change.position.y.coerceIn(arcTopY, arcBotY)
                                var clampedFrac = (1f - (dragY - arcTopY) / (arcBotY - arcTopY)).coerceIn(0f, 1f)
                                
                                if (paramNameUpper == "LENS") {
                                    val steps = 3
                                    val step = (clampedFrac * steps).roundToInt()
                                    clampedFrac = step.toFloat() / steps
                                }
                                
                                if (abs(clampedFrac - previousTickFraction) > 0.04f) {
                                    previousTickFraction = clampedFrac
                                }
                                
                                currentOnFractionChanged(clampedFrac)
                            }
                        },
                        onDragEnd = {
                            currentOnDragEnd()
                        },
                        onDragCancel = {
                            currentOnDragEnd()
                        }
                    )
                }
        ) {
            val cW       = size.width
            val cH       = size.height
            val rPx      = radiusDp.toPx()
            val cx       = if (isLeftSide) 0f else cW
            val cy       = cH / 2f

            // ── Tick marks along arc ─────────────────────────────────────────
            val numTicks = 24
            for (i in 0..numTicks) {
                val t        = i.toFloat() / numTicks
                val angleDeg = arcStart + t * arcSweep
                val rad      = Math.toRadians(angleDeg.toDouble()).toFloat()
                val isLong   = i % 4 == 0
                val halfLen  = if (isLong) 8.dp.toPx() else 4.dp.toPx()

                val edgeFade = when {
                    t < 0.18f -> t / 0.18f
                    t > 0.82f -> (1f - t) / 0.18f
                    else      -> 1f
                }
                val tickAlpha = (edgeFade * 0.45f).coerceIn(0.05f, 0.45f)

                val cosA = cos(rad); val sinA = sin(rad)
                drawLine(
                    color    = CineOnSurface.copy(alpha = tickAlpha),
                    start    = Offset(cx + (rPx - halfLen) * cosA, cy + (rPx - halfLen) * sinA),
                    end      = Offset(cx + (rPx + halfLen) * cosA, cy + (rPx + halfLen) * sinA),
                    strokeWidth = 1.5.dp.toPx(),
                    cap      = StrokeCap.Round
                )
            }

            // ── Main accent arc line ─────────────────────────────────────────
            drawArc(
                color     = CinePrimary.copy(alpha = 0.85f),
                startAngle = arcStart, sweepAngle = arcSweep,
                useCenter = false,
                topLeft   = Offset(cx - rPx, cy - rPx),
                size      = Size(rPx * 2, rPx * 2),
                style     = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )

            // ── Handle position ──────────────────────────────────────────────
            val handleSweep = 100f
            val handleOffset = 10f

            val correctHandleAngleDeg = if (isLeftSide) {
                (60f - handleOffset - fraction * handleSweep + 360f) % 360f
            } else {
                120f + handleOffset + fraction * handleSweep
            }
            
            val handleRad = Math.toRadians(correctHandleAngleDeg.toDouble()).toFloat()
            val hx = cx + rPx * cos(handleRad)
            val hy = cy + rPx * sin(handleRad)

            // Handle: Thick vertical line "|" rotated tangentially
            val handleW = 6.dp.toPx()
            val handleH = 26.dp.toPx()
            
            withTransform({
                rotate(degrees = correctHandleAngleDeg + 90f, pivot = Offset(hx, hy))
            }) {
                drawRoundRect(
                    color = CinePrimary,
                    topLeft = Offset(hx - handleW / 2f, hy - handleH / 2f),
                    size = Size(handleW, handleH),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
            }

            // ── Value text beside handle ─────────────────────────────────────
            val valLayout = textMeasurer.measure(
                text  = displayValue,
                style = TextStyle(
                    color      = CineOnSurface,
                    fontSize   = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            )
            val textGap = 16.dp.toPx()
            val textX = if (isLeftSide) {
                hx + textGap
            } else {
                hx - valLayout.size.width - textGap
            }
            drawText(
                textLayoutResult = valLayout,
                topLeft = Offset(textX, hy - valLayout.size.height / 2f)
            )
        }
        
    }
}
