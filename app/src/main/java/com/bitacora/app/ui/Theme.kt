package com.bitacora.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0B141A)
val Panel = Color(0xFF202C33)
val Panel2 = Color(0xFF2A3942)
val Accent = Color(0xFF00A884)
val OnAccent = Color(0xFF06231C)
val Txt = Color(0xFFE9EDEF)
val TxtDim = Color(0xFF8696A0)
val TxtDim2 = Color(0xFF667781)
val BubbleIn = Color(0xFF202C33)
val BubbleOut = Color(0xFF005C4B)
val Danger = Color(0xFFD36A5C)

@Composable
fun BitacoraTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Accent,
        onPrimary = OnAccent,
        primaryContainer = Color(0xFF0F3B34),
        onPrimaryContainer = Color(0xFF9EEED7),
        secondary = Accent,
        onSecondary = OnAccent,
        secondaryContainer = Color(0xFF0F3B34),
        onSecondaryContainer = Color(0xFF9EEED7),
        background = Bg,
        onBackground = Txt,
        surface = Panel,
        onSurface = Txt,
        surfaceVariant = Panel2,
        onSurfaceVariant = TxtDim,
        outline = TxtDim2,
        error = Danger
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
