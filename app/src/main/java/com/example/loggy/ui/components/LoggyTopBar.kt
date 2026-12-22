package com.example.loggy.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.loggy.theme.*

@Composable
fun LoggyTopBar(
    isRecording: Boolean,
    timecode: String,
    logProfile: String,
    // Left params
    zoom: String,
    fps: String,
    sht: String,
    foc: String,
    // Right params
    iso: String,
    wb: String,
    ev: String,
    tint: String,
    // Active selection for arc slider
    activeParam: String?,
    onParamTapped: (String) -> Unit,
    // Record
    onRecordToggle: () -> Unit,
    // Icons
    onSettingsClick: () -> Unit,
    onMediaClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "rec_pulse")
    val recAlpha by infiniteTransition.animateFloat(
        initialValue = 1f, targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(750, easing = LinearEasing), RepeatMode.Reverse),
        label = "rec_blink"
    )
    val tallyScale by infiniteTransition.animateFloat(
        initialValue = 1f, targetValue = 1.2f,
        animationSpec = infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "tally_scale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(Color(0x56000000), Color(0x3D000000), Color.Transparent))
            )
            .displayCutoutPadding()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // ── LEFT GROUP: ZOOM · FPS · SHT · FOC ───────────────────────────
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TopParamCell(label = "ZOOM", value = zoom,
                    isActive = activeParam == "ZOOM", onClick = { onParamTapped("ZOOM") })
                TopParamCell(label = "FPS", value = fps,
                    isActive = activeParam == "FPS", onClick = { onParamTapped("FPS") })
                TopParamCell(label = "SHT", value = sht,
                    isActive = activeParam == "SHT", onClick = { onParamTapped("SHT") })
                TopParamCell(label = "FOC", value = foc,
                    isActive = activeParam == "FOC", onClick = { onParamTapped("FOC") })
            }

            // ── CENTER: Settings · Timecode · Media ──────────────────────────
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = CineOnSurface,
                    modifier = Modifier.clickable { onSettingsClick() }.padding(8.dp)
                )

                Row(
                    modifier = Modifier
                        .background(Color(0x99000000), RoundedCornerShape(6.dp))
                        .border(
                            1.dp,
                            if (isRecording) CineRecordRed.copy(alpha = 0.6f) else Color(0x2AFFFFFF),
                            RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = null,
                        tint = if (isRecording) CineRecordRed.copy(alpha = recAlpha) else CineOnSurfaceVariant,
                        modifier = Modifier
                            .size(14.dp)
                            .scale(if (isRecording) tallyScale else 1f)
                    )
                    Text(
                        text = timecode,
                        color = if (isRecording) CineRecordRed else CineOnSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.sp
                    )
                }

                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Media",
                    tint = CineOnSurface,
                    modifier = Modifier.clickable { onMediaClick() }.padding(8.dp)
                )
            }

            // ── RIGHT GROUP + RECORD ─────────────────────────────────────────
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TopParamCell(label = "ISO", value = iso,
                    isActive = activeParam == "ISO", onClick = { onParamTapped("ISO") })
                TopParamCell(label = "WB", value = wb,
                    isActive = activeParam == "WB", onClick = { onParamTapped("WB") })
                TopParamCell(label = "EV", value = ev,
                    isActive = activeParam == "EV", onClick = { onParamTapped("EV") })
                TopParamCell(label = "TINT", value = tint,
                    isActive = activeParam == "TINT", onClick = { onParamTapped("TINT") })
                
                // ── RECORD BUTTON (60dp) ─────────────────────────────────────
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0A0A))
                        .border(2.dp, CineOnSurface.copy(alpha = 0.75f), CircleShape)
                        .clickable { onRecordToggle() },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isRecording) 20.dp else 34.dp)
                            .clip(if (isRecording) RoundedCornerShape(5.dp) else CircleShape)
                            .background(CineRecordRed)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopParamCell(
    label: String,
    value: String,
    isActive: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (isActive) CinePrimary.copy(alpha = 0.15f) else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = if (isActive) CinePrimary else CineOutline,
            fontSize = 7.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.5.sp
        )
        Text(
            text = value,
            color = if (isActive) CinePrimary else CineOnSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}
