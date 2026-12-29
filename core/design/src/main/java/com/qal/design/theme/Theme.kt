package com.qal.design.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

private val LocalQalColors = staticCompositionLocalOf { QalLightColors }
private val LocalQalType = staticCompositionLocalOf { QalTypeScale }
private val LocalQalSpacing = staticCompositionLocalOf { QalSpacing() }
private val LocalQalShapes = staticCompositionLocalOf { QalShapes() }
private val LocalQalSizes = staticCompositionLocalOf { QalSizes() }
private val LocalQalMotion = staticCompositionLocalOf { QalMotionPolicy(reducedMotion = false) }

/** Token access for screens: `QalTheme.colors.accent`, `QalTheme.motion.shared()`. */
object QalTheme {
    val colors: QalColors
        @Composable @ReadOnly get() = LocalQalColors.current

    val type: QalType
        @Composable @ReadOnly get() = LocalQalType.current

    val spacing: QalSpacing
        @Composable @ReadOnly get() = LocalQalSpacing.current

    val shapes: QalShapes
        @Composable @ReadOnly get() = LocalQalShapes.current

    val sizes: QalSizes
        @Composable @ReadOnly get() = LocalQalSizes.current

    val motion: QalMotionPolicy
        @Composable @ReadOnly get() = LocalQalMotion.current
}

/**
 * Reads the system animator duration scale. A scale of 0 means the user asked
 * for animations to be removed, which is the signal we treat as reduced motion
 * (it also covers "Remove animations" in accessibility settings).
 */
@Composable
fun rememberAnimatorDurationScale(): Float {
    val context = LocalContext.current
    val scale = remember { mutableFloatStateOf(readAnimatorDurationScale(context)) }
    return scale.floatValue
}

private fun readAnimatorDurationScale(context: Context): Float = try {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
} catch (ignored: Settings.SettingNotFoundException) {
    1f
}

@Composable
fun QalTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** The editor is always dark, in both system modes. */
    editor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = when {
        editor -> QalEditorColors
        darkTheme -> QalDarkColors
        else -> QalLightColors
    }
    val motion = QalMotionPolicy(reducedMotion = rememberAnimatorDurationScale() == 0f)

    CompositionLocalProvider(
        LocalQalColors provides colors,
        LocalQalType provides QalTypeScale,
        LocalQalSpacing provides QalSpacing(),
        LocalQalShapes provides QalShapes(),
        LocalQalSizes provides QalSizes(),
        LocalQalMotion provides motion,
    ) {
        androidx.compose.material3.MaterialTheme(
            colorScheme = colors.toMaterialColors(),
            typography = QalTypeScale.toMaterialTypography(),
            shapes = androidx.compose.material3.Shapes(
                extraSmall = QalShapes().chip,
                small = QalShapes().chip,
                medium = QalShapes().thumbnail,
                large = QalShapes().card,
                extraLarge = QalShapes().sheet,
            ),
            content = content,
        )
    }
}

/** Convenience for previews and tests. */
@Stable
fun qalMotionPolicy(reducedMotion: Boolean = false) = QalMotionPolicy(reducedMotion)
