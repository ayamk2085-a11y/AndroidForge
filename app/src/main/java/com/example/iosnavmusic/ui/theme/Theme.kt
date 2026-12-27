package com.example.iosnavmusic.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val IosScheme = lightColorScheme(
    primary = Color(0xFF007AFF),
    background = Color(0xFFF2F2F7),
    surface = Color.White
)

@Composable
fun IosNavMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = IosScheme,
        content = content
    )
}
