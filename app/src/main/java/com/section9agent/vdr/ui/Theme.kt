package com.section9agent.vdr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Two looks, picked like a phone's light/dark theme:
 *  - Light = "Aero gloss": sky-blue backdrop, glossy white glass cards, glossy green/blue orb buttons.
 *  - Dark  = "Gloss pro console": piano-black panels with a sheen, chrome-white and candy-red buttons.
 */
data class Palette(
    val dark: Boolean,
    val bg: Color,               // solid fallback
    val backdrop: Brush,         // whole-screen background
    val glow: Color,             // soft light spot on the backdrop
    val card: Brush,             // card fill (top -> bottom)
    val cardRaised: Brush,       // selected / playing card
    val cardBorder: Color,
    val cardShadow: Color,
    val gloss: Float,            // strength of the top-half highlight
    val surface: Color,          // flat surface (nav bar, tabs)
    val surfaceHi: Color,
    val primary: Color,          // main buttons (Rip, Look up)
    val onPrimary: Color,
    val accent: Color,           // second accent (rip button, progress, ticks)
    val accentText: Color,       // accent readable as text on a card
    val onAccent: Color,
    val accentFill: Color,       // accent when it is a filled button (white label on top)
    val info: Color,             // icons, links, highlights
    val text: Color,
    val muted: Color,
    val good: Color,
    val bad: Color,
    val warn: Color,
    val headline: Brush,         // big app titles
    val artBg: Color,
)

private val AeroLight = Palette(
    dark = false,
    bg = Color(0xFFBFE6FF),
    backdrop = Brush.verticalGradient(listOf(Color(0xFF3FB6FF), Color(0xFF9FDBFF), Color(0xFFD6F0FF), Color(0xFFEFF9FF))),
    glow = Color.White,
    card = Brush.verticalGradient(listOf(Color(0xF7FFFFFF), Color(0xE6E2F2FF))),
    cardRaised = Brush.verticalGradient(listOf(Color(0xFFF2FAFF), Color(0xFFC4E3FF))),
    cardBorder = Color(0xFFFFFFFF),
    cardShadow = Color(0x55005AA0),
    gloss = 0.55f,
    surface = Color(0xF2F4FBFF),
    surfaceHi = Color(0xFFD7EDFF),
    primary = Color(0xFF0A66AD),
    onPrimary = Color.White,
    accent = Color(0xFF17680F),
    accentText = Color(0xFF17680F),
    onAccent = Color.White,
    accentFill = Color(0xFF17680F),
    info = Color(0xFF053F75),
    text = Color(0xFF0B3D6E),
    muted = Color(0xFF1C3F63),
    good = Color(0xFF0C5410),
    bad = Color(0xFF9C1029),
    warn = Color(0xFF6E3F00),
    headline = Brush.verticalGradient(listOf(Color(0xFF0B4683), Color(0xFF062A52))),
    artBg = Color(0xFF1E7FD6),
)

private val GlossDark = Palette(
    dark = true,
    bg = Color(0xFF07090D),
    backdrop = Brush.verticalGradient(listOf(Color(0xFF161C27), Color(0xFF0B0E14), Color(0xFF05070A))),
    glow = Color(0xFF2A3446),
    card = Brush.verticalGradient(listOf(Color(0xFF262E3C), Color(0xFF12161E))),
    cardRaised = Brush.verticalGradient(listOf(Color(0xFF34202A), Color(0xFF171A22))),
    cardBorder = Color(0xFF323C4E),
    cardShadow = Color(0xCC000000),
    gloss = 0.12f,
    surface = Color(0xFF12161E),
    surfaceHi = Color(0xFF242C3A),
    primary = Color(0xFFF2F4F7),
    onPrimary = Color(0xFF0B0E14),
    accent = Color(0xFFFF4655),
    accentText = Color(0xFFFF97A1),
    onAccent = Color(0xFF0B0E14),
    accentFill = Color(0xFFC41C2C),
    info = Color(0xFFA9C1E8),
    text = Color(0xFFEEF2F8),
    muted = Color(0xFFB4BED0),
    good = Color(0xFF4BE3A2),
    bad = Color(0xFFFF97A1),
    warn = Color(0xFFFFC857),
    headline = Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFB8C2D3), Color(0xFF8A96AB))),
    artBg = Color(0xFF2F6BFF),
)

val LocalPalette = staticCompositionLocalOf { GlossDark }

/**
 * Color names used across the screens. They read the active palette, so every screen follows
 * light/dark automatically. (Names kept from the first theme so the screens didn't need rewriting.)
 */
object Neon {
    val P: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val Bg: Color @Composable @ReadOnlyComposable get() = P.bg
    val Surface: Color @Composable @ReadOnlyComposable get() = P.surface
    val SurfaceHi: Color @Composable @ReadOnlyComposable get() = P.surfaceHi
    val Blue: Color @Composable @ReadOnlyComposable get() = P.primary
    val Pink: Color @Composable @ReadOnlyComposable get() = P.accent
    val PinkText: Color @Composable @ReadOnlyComposable get() = P.accentText
    val Cyan: Color @Composable @ReadOnlyComposable get() = P.info
    val Purple: Color @Composable @ReadOnlyComposable get() = P.artBg
    val Text: Color @Composable @ReadOnlyComposable get() = P.text
    val Muted: Color @Composable @ReadOnlyComposable get() = P.muted
    val Good: Color @Composable @ReadOnlyComposable get() = P.good
    val Bad: Color @Composable @ReadOnlyComposable get() = P.bad
    val Warn: Color @Composable @ReadOnlyComposable get() = P.warn
    val Headline: Brush @Composable @ReadOnlyComposable get() = P.headline
}

val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)

private val type = Typography().let { t ->
    t.copy(
        // Keep every size here in sp: text fields animate between these styles and crash on mixed units
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp),
        labelSmall = t.labelSmall.copy(fontFamily = FontFamily.Monospace)
    )
}

/** mode: "system", "light" or "dark". */
@Composable
fun isDarkMode(mode: String): Boolean = when (mode) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun VdrTheme(dark: Boolean, content: @Composable () -> Unit) {
    val p = if (dark) GlossDark else AeroLight
    val scheme = if (dark) darkColorScheme(
        primary = p.primary, onPrimary = p.onPrimary, secondary = p.accent, onSecondary = p.onAccent,
        secondaryContainer = p.surfaceHi, onSecondaryContainer = p.text, tertiary = p.info,
        background = p.bg, onBackground = p.text, surface = p.surface, onSurface = p.text,
        surfaceVariant = p.surfaceHi, onSurfaceVariant = p.muted, surfaceContainer = p.surface,
        surfaceContainerHigh = p.surfaceHi, surfaceContainerHighest = p.surfaceHi, surfaceContainerLow = p.surface,
        outline = Color(0xFF3A4558), error = p.bad
    ) else lightColorScheme(
        primary = p.info, onPrimary = p.onPrimary, secondary = p.accent, onSecondary = p.onAccent,
        secondaryContainer = p.surfaceHi, onSecondaryContainer = p.text, tertiary = p.info,
        background = p.bg, onBackground = p.text, surface = p.surface, onSurface = p.text,
        surfaceVariant = p.surfaceHi, onSurfaceVariant = p.muted, surfaceContainer = p.surface,
        surfaceContainerHigh = p.surfaceHi, surfaceContainerHighest = p.surfaceHi, surfaceContainerLow = p.surface,
        outline = Color(0xFF8DBDE6), error = p.bad
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = type) {
            // Without this, text and icons that don't name a colour fall back to black
            CompositionLocalProvider(
                LocalContentColor provides p.text,
                LocalTextStyle provides type.bodyLarge.copy(lineHeight = 1.35.em), // follows each text's own size
                content = content
            )
        }
    }
}

/** Full-screen backdrop: sky with soft sun glints (light) or piano black with a top light (dark). */
@Composable
fun Backdrop(content: @Composable BoxScope.() -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .fillMaxSize()
            .background(p.backdrop)
            .drawWithContent {
                val w = size.width
                val h = size.height
                if (p.dark) {
                    drawRect(Brush.radialGradient(listOf(p.glow.copy(alpha = 0.9f), Color.Transparent),
                        center = Offset(w * 0.5f, -h * 0.05f), radius = w * 0.9f))
                } else {
                    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), Color.Transparent),
                        center = Offset(w * 0.88f, h * 0.06f), radius = w * 0.35f))
                    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(w * 0.08f, h * 0.62f), radius = w * 0.22f))
                    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(w * 0.75f, h * 0.85f), radius = w * 0.18f))
                }
                drawContent()
            }
    ) { content() }
}

/** The shine across the top half of glossy things (drawn over the fill, under the text). */
fun Modifier.gloss(strength: Float): Modifier = drawBehind {
    if (strength > 0f) drawRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = strength), Color.White.copy(alpha = strength * 0.08f)),
            startY = 0f, endY = size.height * 0.5f),
        size = Size(size.width, size.height * 0.5f)
    )
}

/** Glossy card used everywhere instead of a flat Material card. */
@Composable
fun GlossCard(
    modifier: Modifier = Modifier,
    raised: Boolean = false,
    radius: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(radius)
    CompositionLocalProvider(LocalContentColor provides p.text) { Column(
        modifier
            .shadow(if (raised) 12.dp else 8.dp, shape, ambientColor = p.cardShadow, spotColor = p.cardShadow)
            .clip(shape)
            .background(if (raised) p.cardRaised else p.card)
            .border(1.dp, if (raised && p.dark) p.accent.copy(alpha = 0.55f) else p.cardBorder, shape)
            .gloss(p.gloss * if (raised) 1.1f else 1f),
        content = content
    ) }
}

/** Glossy orb-style button (light) / chrome or candy button (dark). */
@Composable
fun GlossButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LocalPalette.current.primary,
    shape: Shape = RoundedCornerShape(26.dp),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val p = LocalPalette.current
    val fill = if (color == p.accent) p.accentFill else color
    val base = if (enabled) fill else fill.copy(alpha = 0.35f)
    val top = lerp(base, Color.White, if (p.dark) 0.25f else 0.3f)
    val bottom = lerp(base, Color.Black, 0.25f)
    val onColor = when {
        color == p.primary -> p.onPrimary
        color == p.accent -> Color.White
        else -> if ((color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f) > 0.6f) Color(0xFF0B0E14) else Color.White
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent, contentColor = onColor,
            disabledContainerColor = Color.Transparent, disabledContentColor = onColor.copy(alpha = 0.6f)
        ),
        modifier = modifier
            .shadow(if (enabled) 6.dp else 0.dp, shape, ambientColor = base, spotColor = base)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, base, bottom)))
            .border(1.dp, lerp(base, Color.White, 0.5f).copy(alpha = 0.8f), shape)
            .gloss(if (p.dark) 0.22f else 0.32f),
        content = content
    )
}
