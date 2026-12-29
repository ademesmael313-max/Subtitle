package com.qal.export

import android.graphics.Canvas
import androidx.media3.transformer.VideoFrameProcessor
import com.qal.model.Caption
import com.qal.render.CaptionRenderer
import com.qal.render.CaptionStyle
import com.qal.render.FrameSpec

/**
 * Draws captions onto each decoded frame during export.
 *
 * The drawing itself is the same [CaptionRenderer] the preview uses, with the same
 * [FrameSpec] and the same timestamp the frame carries — which is the whole point:
 * there is no second text layout anywhere in the app.
 *
 * > **VERIFY ON FIRST BUILD.** This is the only file that touches the media3
 * > Transformer frame-processing API. It is written against the 1.5.x shape
 * > (`VideoFrameProcessor.queueInputFrame` / `getPendingOutputFrames`, frames
 * > carrying a `Bitmap` and a presentation time). If the signatures differ, only
 * > this file changes; nothing above it does.
 */
class CaptionFrameProcessor(
    private val renderer: CaptionRenderer,
    private val frame: FrameSpec,
    private val captions: List<Caption>,
    private val style: CaptionStyle,
    private val isEthiopic: Boolean,
) : VideoFrameProcessor {

    private val pending = ArrayDeque<VideoFrameProcessor.OutputFrame>()

    override fun queueInputFrame(inputFrame: VideoFrameProcessor.InputFrame) {
        val bitmap = inputFrame.bitmap
        val canvas = Canvas(bitmap)
        // The frame's own timestamp drives the animation, so a dropped or repeated
        // frame cannot shift the caption timing.
        val timeMs = inputFrame.presentationTimeUs / 1_000L
        renderer.drawFrame(canvas, frame, captions, style, timeMs, isEthiopic)
        pending.add(VideoFrameProcessor.OutputFrame(bitmap, inputFrame.presentationTimeUs))
    }

    override fun getPendingOutputFrames(): List<VideoFrameProcessor.OutputFrame> {
        if (pending.isEmpty()) return emptyList()
        val frames = pending.toList()
        pending.clear()
        return frames
    }

    override fun release() {
        pending.clear()
    }
}
