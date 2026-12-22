package com.example.loggy.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = CinePrimary,
    onPrimary = CineSurfaceLowest,
    primaryContainer = CinePrimaryContainer,
    secondary = CineSecondaryFixed,
    tertiary = CineTertiary,
    background = CineSurface,
    surface = CineSurfaceContainer,
    onBackground = CineOnSurface,
    onSurface = CineOnSurface
)

private val LightColorScheme = darkColorScheme(
    primary = CinePrimary,
    onPrimary = CineSurfaceLowest,
    background = CineSurface,
    surface = CineSurfaceContainer,
    onBackground = CineOnSurface,
    onSurface = CineOnSurface
)

@Composable
fun LoggyTheme(
    darkTheme: Boolean = true, // Force dark mode for Cine-Technical HUD
    dynamicColor: Boolean = false, // Preserve strict dark industrial color scheme
    content: @Composable () -> Unit,
) {
    val colorScheme = DarkColorScheme
    MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}

