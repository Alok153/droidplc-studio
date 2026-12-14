package com.droidplc.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Industrial palette ---------------------------------------------------------
val NeonGreen = Color(0xFF00E676) // energized power flow
val NeonGreenDim = Color(0x3300E676)
val DeepBackground = Color(0xFF0B1210)
val PanelDark = Color(0xFF121E1B)
val PanelDarkAlt = Color(0xFF0F1A17)
val SurfacePanel = Color(0xFF16211E)
val WireGray = Color(0xFF546E7A)  // inactive wires (steel gray)
val WireGrayDim = Color(0xFF37474F)
val AmberStatus = Color(0xFFFFB300)
val TextPale = Color(0xFFCFE8DC)
val TextFaint = Color(0xFF7C988E)
val CircuitBlue = Color(0xFF7FD4FF)
val TimerGold = Color(0xFFFFD54F)
val DestructiveRed = Color(0xFFEF5350)

@Composable
fun DroidPlcTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = NeonGreen,
            onPrimary = Color(0xFF00220F),
            secondary = CircuitBlue,
            background = DeepBackground,
            onBackground = TextPale,
            surface = PanelDark,
            onSurface = TextPale,
            surfaceVariant = SurfacePanel,
            onSurfaceVariant = TextFaint,
            error = DestructiveRed,
        ),
        content = content,
    )
}
