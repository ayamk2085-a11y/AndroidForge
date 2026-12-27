package com.example.iosnavmusic.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val IosLight = lightColorScheme(
    primary = Color(0xFF007AFF),
    background = Color(0xFFF2F2F7),
    surface = Color.White
)

@Composable
fun IosNavMusicTheme(darkTheme: Boolean = false, amoled: Boolean = false, content: @Composable () -> Unit) {
    val dark = darkColorScheme(
        primary = Color(0xFF0A84FF),
        background = if (amoled) Color.Black else Color(0xFF0B0E13),
        surface = if (amoled) Color.Black else Color(0xFF12161C)
    )
    MaterialTheme(
        colorScheme = if (darkTheme) dark else IosLight,
        content = content
    )
}
