package com.qal.editor

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView

/**
 * Light, single-shot haptics for snapping.
 *
 * A haptic must never repeat while a finger is held still, so callers pass the
 * boundary they snapped to and the helper only fires when it changes. `CLOCK_TICK`
 * (API 27+) is the right weight for a magnetic snap; `LONG_PRESS` is the fallback
 * on API 26.
 */
class SnapHaptics(private val enabled: Boolean = true) {
    private var lastBoundary: Long? = null

    fun onSnap(view: View, boundaryMs: Long?) {
        if (!enabled || boundaryMs == null) return
        if (boundaryMs == lastBoundary) return
        lastBoundary = boundaryMs
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            HapticFeedbackConstants.CLOCK_TICK
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(constant)
    }

    fun onDragEnd() {
        lastBoundary = null
    }
}

/** Remembers one [SnapHaptics] for the lifetime of the timeline. */
@Composable
fun rememberSnapHaptics(enabled: Boolean = true): SnapHaptics {
    val view = LocalView.current
    return androidx.compose.runtime.remember(view, enabled) { SnapHaptics(enabled) }
}
