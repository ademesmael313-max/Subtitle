package com.qal.design.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable

/**
 * The single source of motion truth. Every animation in the app takes its
 * duration, easing or spring from here, so the product can be retuned in one
 * file and so reduced-motion degrades everything at once.
 */
object QalDurations {
    const val Instant = 90
    const val Fast = 150
    const val Normal = 240
    const val Shared = 400
    const val Slow = 520
    /** Reduced-motion replacements: a fade, never a travel. */
    const val ReducedFade = 120
}

object QalEasings {
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Emphasized: Easing = CubicBezierEasing(0.3f, 0f, 0f, 1f)
    val Decelerate: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)
    val Accelerate: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)
}

/**
 * Motion policy for the current system setting.
 *
 * [reducedMotion] collapses travel animations to short fades. Every spec
 * returned here is interruptible by construction: `Animatable` and
 * `animate*AsState` both retarget in flight, and springs settle without a
 * hard stop.
 */
@Immutable
data class QalMotionPolicy(val reducedMotion: Boolean) {

    fun <T> fade(durationMillis: Int = QalDurations.ReducedFade): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMillis, easing = QalEasings.Standard)

    fun <T> standard(durationMillis: Int = QalDurations.Normal): FiniteAnimationSpec<T> =
        if (reducedMotion) fade() else tween(durationMillis = durationMillis, easing = QalEasings.Standard)

    fun <T> shared(): FiniteAnimationSpec<T> =
        if (reducedMotion) fade() else tween(durationMillis = QalDurations.Shared, easing = QalEasings.Emphasized)

    fun <T> emphasized(durationMillis: Int = QalDurations.Normal): FiniteAnimationSpec<T> =
        if (reducedMotion) fade() else tween(durationMillis = durationMillis, easing = QalEasings.Emphasized)

    fun <T> snappy(): FiniteAnimationSpec<T> =
        if (reducedMotion) fade() else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
            visibilityThreshold = 0.01f,
        )

    fun <T> gentle(): FiniteAnimationSpec<T> =
        if (reducedMotion) fade() else spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
            visibilityThreshold = 0.01f,
        )
}
