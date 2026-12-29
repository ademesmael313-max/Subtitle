package com.qal.model

import kotlin.math.abs

/**
 * Magnetic snapping to word boundaries.
 *
 * A handle being dragged never jumps on its own: it only snaps when the drag
 * comes within [thresholdMs] of a boundary, and it reports `snapped = true` so the
 * caller can fire a light haptic exactly once per boundary crossed.
 */
class SnapEngine(
    boundaries: List<Long>,
    val thresholdMs: Long = DEFAULT_THRESHOLD_MS,
) {
    private val sorted: LongArray = boundaries.filter { it >= 0 }.distinct().sorted().toLongArray()

    val size: Int get() = sorted.size

    fun snap(ms: Long): SnapResult {
        val nearest = nearest(ms) ?: return SnapResult(ms, snapped = false, boundaryMs = null)
        val distance = abs(nearest - ms)
        return if (distance <= thresholdMs) {
            SnapResult(nearest, snapped = true, boundaryMs = nearest)
        } else {
            SnapResult(ms, snapped = false, boundaryMs = null)
        }
    }

    /** The closest boundary, or `null` when there is none. */
    fun nearest(ms: Long): Long? {
        if (sorted.isEmpty()) return null
        var low = 0
        var high = sorted.size - 1
        while (low < high) {
            val mid = (low + high) / 2
            if (sorted[mid] < ms) low = mid + 1 else high = mid
        }
        val upper = sorted[low]
        val lower = if (low > 0) sorted[low - 1] else return upper
        return if (abs(lower - ms) <= abs(upper - ms)) lower else upper
    }

    fun boundariesIn(range: LongRange): List<Long> =
        sorted.asSequence().filter { it in range }.toList()

    companion object {
        const val DEFAULT_THRESHOLD_MS = 120L
    }
}

data class SnapResult(
    val ms: Long,
    val snapped: Boolean,
    val boundaryMs: Long?,
)

/**
 * Snaps a dragged edge without ever crossing the caption's other edge.
 *
 * [isStart] decides which side is being dragged; the result is clamped so a
 * caption can never invert or shrink below [minDurationMs].
 */
fun snapEdge(
    engine: SnapEngine,
    ms: Long,
    otherEdgeMs: Long,
    isStart: Boolean,
    minDurationMs: Long = MIN_CAPTION_DURATION_MS,
    maxDurationMs: Long? = null,
): SnapResult {
    val snapped = engine.snap(ms)
    val candidate = snapped.ms
    val clamped = if (isStart) {
        candidate.coerceAtMost(otherEdgeMs - minDurationMs).coerceAtLeast(0)
    } else {
        candidate.coerceAtLeast(otherEdgeMs + minDurationMs).let { value ->
            maxDurationMs?.let { value.coerceAtMost(it) } ?: value
        }
    }
    return snapped.copy(ms = clamped)
}
