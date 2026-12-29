package com.qal.design.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color

/**
 * Warm neutrals plus a single vivid accent. The editor is always dark so the
 * footage is the brightest thing on screen; everything else follows the system.
 */
@Immutable
data class QalColors(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val surfaceContainer: Color,
    val onBackground: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val onAccent: Color,
    val outline: Color,
    val outlineVariant: Color,
    val scrim: Color,
    val isEditor: Boolean,
    /** Overlap / reading-speed warnings in the timeline. */
    val warning: Color = Color(0xFFE5484D),
    /** The playhead line. */
    val playhead: Color = Color(0xFFFF6B3D),
)

private object Warm {
    val Paper = Color(0xFFFFFDFA)
    val Warm0 = Color(0xFFFBF6F0)
    val Warm50 = Color(0xFFF4EBE1)
    val Warm100 = Color(0xFFEADFD2)
    val Warm200 = Color(0xFFD8C7B4)
    val Warm300 = Color(0xFFB9A48E)
    val Warm400 = Color(0xFF96816C)
    val Warm500 = Color(0xFF73614F)
    val Warm600 = Color(0xFF544738)
    val Warm700 = Color(0xFF3A3027)
    val Warm800 = Color(0xFF241E19)
    val Warm900 = Color(0xFF17130F)
    val Warm950 = Color(0xFF0E0B09)
    val Ink = Color(0xFF1B1611)
}

private object Accent {
    val Coral = Color(0xFFFF6B3D)
    val CoralSoft = Color(0xFFFF8F68)
    val CoralDeep = Color(0xFFD94E22)
}

val QalLightColors = QalColors(
    background = Warm.Paper,
    surface = Warm.Warm0,
    surfaceVariant = Warm.Warm50,
    surfaceContainer = Warm.Warm0,
    onBackground = Warm.Ink,
    onSurface = Warm.Ink,
    onSurfaceVariant = Warm.Warm500,
    primary = Accent.CoralDeep,
    onPrimary = Warm.Paper,
    accent = Accent.Coral,
    onAccent = Warm.Paper,
    outline = Warm.Warm200,
    outlineVariant = Warm.Warm100,
    scrim = Warm.Warm950.copy(alpha = 0.45f),
    isEditor = false,
)

val QalDarkColors = QalColors(
    background = Warm.Warm950,
    surface = Warm.Warm900,
    surfaceVariant = Warm.Warm800,
    surfaceContainer = Warm.Warm800,
    onBackground = Warm.Warm50,
    onSurface = Warm.Warm50,
    onSurfaceVariant = Warm.Warm300,
    primary = Accent.CoralSoft,
    onPrimary = Warm.Warm950,
    accent = Accent.Coral,
    onAccent = Warm.Warm950,
    outline = Warm.Warm700,
    outlineVariant = Warm.Warm800,
    scrim = Warm.Warm950.copy(alpha = 0.6f),
    isEditor = false,
)

/** The editor is dark in both system modes: footage must be the brightest thing. */
val QalEditorColors = QalDarkColors.copy(
    background = Color(0xFF0B0A09),
    surface = Color(0xFF14110E),
    surfaceVariant = Color(0xFF1D1915),
    surfaceContainer = Color(0xFF14110E),
    isEditor = true,
)

@Stable
fun QalColors.toMaterialColors() = if (isEditor || this === QalDarkColors) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        secondary = accent,
        onSecondary = onAccent,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainer = surfaceContainer,
        outline = outline,
        outlineVariant = outlineVariant,
        scrim = scrim,
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        secondary = accent,
        onSecondary = onAccent,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainer = surfaceContainer,
        outline = outline,
        outlineVariant = outlineVariant,
        scrim = scrim,
    )
}
