package com.qal.export

import com.qal.model.Caption
import com.qal.render.CaptionStyle
import com.qal.render.FrameSpec

/** What to render, and how. */
data class ExportRequest(
    val projectId: String,
    val sourcePath: String,
    val durationMs: Long,
    val frame: FrameSpec,
    val style: CaptionStyle,
    val captions: List<Caption>,
    val isEthiopic: Boolean,
    val includeSrt: Boolean = false,
    val includeVtt: Boolean = false,
    val brandPresetName: String? = null,
)

/** Why an export failed, phrased for a human. */
enum class ExportFailureReason {
    NOT_ENOUGH_STORAGE,
    SOURCE_UNREADABLE,
    ENCODER_FAILED,
    CANCELLED,
    UNSUPPORTED_INPUT,
}

data class ExportFailure(
    val reason: ExportFailureReason,
    val detail: String? = null,
)

/** The finished artefact, or the reason it never happened. */
sealed interface ExportOutcome {
    data class Success(val outputPath: String, val durationMs: Long) : ExportOutcome
    data class Failure(val failure: ExportFailure) : ExportOutcome
}

/**
 * How HDR input is handled.
 *
 * Media3 decodes HDR (BT.2020 PQ/HLG) through the platform decoder, which tone-maps
 * to SDR for display; the encoder writes BT.709 SDR. That is a deliberate,
 * documented conversion rather than a silent one: an HDR clip exports as a
 * correctly-exposed SDR MP4 that plays everywhere, and the original file on the
 * device is untouched.
 */
object HdrPolicy {
    const val SUMMARY = "HDR input is tone-mapped to SDR BT.709 by the platform decoder before encoding."
}
