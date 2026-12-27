package com.familyguard.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val GlassDarkScheme = darkColorScheme(
    primary = Accent,
    onPrimary = BgDeep,
    secondary = TextSecondary,
    background = BgDeep,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassFill,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder,
    error = Danger
)

@Composable
fun FamilyGuardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GlassDarkScheme,
        typography = AppTypography,
        content = content
    )
}
