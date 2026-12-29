package com.qal.render

import com.qal.model.Caption

/**
 * Sidecar subtitle files, generated from the same captions the renderer draws.
 *
 * Pure string building, so it is unit-tested on a JVM and produces byte-identical
 * output on every device. Times are integer milliseconds, formatted once.
 */
object SubtitleExport {

    fun toSrt(captions: List<Caption>): String = buildString {
        captions.sortedBy { it.startMs }.forEachIndexed { index, caption ->
            append(index + 1).append('\n')
            append(timestamp(caption.startMs, comma = true))
            append(" --> ")
            append(timestamp(caption.endMs, comma = true))
            append('\n')
            append(clean(caption.text)).append("\n\n")
        }
    }

    fun toVtt(captions: List<Caption>): String = buildString {
        append("WEBVTT\n\n")
        captions.sortedBy { it.startMs }.forEachIndexed { index, caption ->
            append(index + 1).append('\n')
            append(timestamp(caption.startMs, comma = false))
            append(" --> ")
            append(timestamp(caption.endMs, comma = false))
            append('\n')
            append(clean(caption.text)).append("\n\n")
        }
    }

    /** Strips characters that break subtitle parsers while keeping the words. */
    private fun clean(text: String): String = text
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .trim()

    private fun timestamp(ms: Long, comma: Boolean): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000
        val minutes = (clamped / 60_000) % 60
        val seconds = (clamped / 1_000) % 60
        val millis = clamped % 1_000
        val separator = if (comma) "," else "."
        return "%02d:%02d:%02d%s%03d".format(hours, minutes, seconds, separator, millis)
    }
}
