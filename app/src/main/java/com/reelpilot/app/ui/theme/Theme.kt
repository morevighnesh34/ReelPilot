package com.reelpilot.app.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val palette = darkColorScheme(
    primary = Color(0xFFB49AFF), onPrimary = Color(0xFF21123E),
    secondary = Color(0xFF7FB4FF), tertiary = Color(0xFF68DFC4),
    background = Color(0xFF0C0D17), onBackground = Color(0xFFF0EEFA),
    surface = Color(0xFF151625), onSurface = Color(0xFFF0EEFA),
    surfaceVariant = Color(0xFF242538), onSurfaceVariant = Color(0xFFB9B6CD),
    error = Color(0xFFFFB1B8)
)

@Composable
fun ReelPilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = palette, typography = Typography(), content = content)
}
