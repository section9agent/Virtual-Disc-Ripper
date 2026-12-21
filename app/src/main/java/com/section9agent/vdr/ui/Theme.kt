package com.section9agent.vdr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Neon {
    val Bg = Color(0xFF0B0820)
    val Surface = Color(0xFF160F33)
    val SurfaceHi = Color(0xFF211852)
    val Blue = Color(0xFF2F8BFF)
    val Pink = Color(0xFFFF2FA8)
    val Cyan = Color(0xFF00E5FF)
    val Purple = Color(0xFF8A4DFF)
    val Text = Color(0xFFE8E4FF)
    val Muted = Color(0xFF9C94C9)
    val Good = Color(0xFF3CFFB0)
    val Bad = Color(0xFFFF5470)
    val Sunset = Brush.horizontalGradient(listOf(Pink, Purple, Blue, Cyan))
}

private val scheme = darkColorScheme(
    primary = Neon.Blue,
    onPrimary = Color.White,
    secondary = Neon.Pink,
    onSecondary = Color.White,
    tertiary = Neon.Cyan,
    background = Neon.Bg,
    onBackground = Neon.Text,
    surface = Neon.Surface,
    onSurface = Neon.Text,
    surfaceVariant = Neon.SurfaceHi,
    onSurfaceVariant = Neon.Muted,
    surfaceContainer = Neon.Surface,
    surfaceContainerHigh = Neon.SurfaceHi,
    surfaceContainerHighest = Neon.SurfaceHi,
    surfaceContainerLow = Neon.Surface,
    outline = Color(0xFF4A3F86),
    error = Neon.Bad
)

private val type = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
        labelSmall = t.labelSmall.copy(fontFamily = FontFamily.Monospace)
    )
}

val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)

@Composable
fun VdrTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}

/** Dark synthwave backdrop: deep purple fading to near-black with a faint sunset glow at the bottom. */
@Composable
fun Backdrop(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF140A36), Neon.Bg, Neon.Bg, Color(0xFF1E0A36))))
    ) { content() }
}
