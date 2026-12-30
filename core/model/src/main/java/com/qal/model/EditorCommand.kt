package com.qal.model

/**
 * Every edit the editor can make, as data.
 *
 * Commands are pure: `applyEditorCommand(document, command)` returns a new
 * document and never touches Android, a database or the clock. That is what lets
 * the same reducer drive the live editor, the undo stack, the autosave writer and
 * the unit tests.
 */
sealed interface EditorCommand {
    val captionId: String? get() = null

    /** Coalescing key: a burst of edits with the same key collapses into one undo step. */
    val coalesceKey: String? get() = null

    data class SetText(
        override val captionId: String,
        val text: String,
    ) : EditorCommand {
        override val coalesceKey: String get() = "text:$captionId"
    }

    data class SetTiming(
        override val captionId: String,
        val startMs: Long,
        val endMs: Long,
    ) : EditorCommand {
        override val coalesceKey: String? get() = null
    }

    /** Splits at a word boundary when one is given, otherwise at [atMs] / the midpoint. */
    data class Split(
        override val captionId: String,
        val atMs: Long? = null,
        val atWordIndex: Int? = null,
    ) : EditorCommand

    data class MergeWithNext(override val captionId: String) : EditorCommand

    data class Delete(override val captionId: String) : EditorCommand

    /** Inserts an empty caption at the playhead, sized to the surrounding gap. */
    data class Insert(val atMs: Long, val text: String = "") : EditorCommand

    /** Tap-to-retime: move the caption's start to the tap, keeping its duration. */
    data class RetimeToTap(
        override val captionId: String,
        val tapMs: Long,
    ) : EditorCommand
}

/** Minimum length a caption may be squeezed to; below this a split is refused. */
const val MIN_CAPTION_DURATION_MS = 120L

/**
 * Applies one command. Returns the same document when the command is a no-op
 * (unknown id, refused split, unchanged text), so callers can compare by
 * identity to decide whether to autosave.
 */
fun applyEditorCommand(
    document: EditorDocument,
    command: EditorCommand,
    makeId: (String) -> String = { seed -> "n-$seed" },
): EditorDocument = when (command) {
    is EditorCommand.SetText -> {
        val caption = document.caption(command.captionId) ?: return document
        if (caption.text == command.text) return document
        document.withCaption(caption.copy(text = command.text))
    }

    is EditorCommand.SetTiming -> {
        val caption = document.caption(command.captionId) ?: return document
        val start = command.startMs.coerceIn(0, document.durationMs)
        val endFloor = (start + MIN_CAPTION_DURATION_MS).coerceAtMost(document.durationMs)
        val end = command.endMs.coerceIn(endFloor, document.durationMs)
        if (caption.startMs == start && caption.endMs == end) return document
        document.withCaption(caption.copy(startMs = start, endMs = end))
    }

    is EditorCommand.Split -> splitCaption(document, command, makeId)

    is EditorCommand.MergeWithNext -> {
        val first = document.caption(command.captionId) ?: return document
        val second = document.nextAfter(command.captionId) ?: return document
        val merged = first.copy(
            endMs = maxOf(first.endMs, second.endMs),
            text = joinText(first.text, second.text),
            words = first.words + second.words.map { it.copy(captionId = first.id) },
            // Null-safe: merging a scored word with an unscored one leaves the
            // merged cue unscored, not falsely confident or falsely doubtful.
            confidence = minOf(first.confidence ?: 1f, second.confidence ?: 1f)
                .takeIf { first.confidence != null && second.confidence != null },
            translation = null,
            flags = (first.flags + second.flags) - CaptionFlag.OVERLAP,
        )
        document.withCaptions(document.captions.filterNot { it.id == second.id } + merged)
    }

    is EditorCommand.Delete -> {
        if (document.caption(command.captionId) == null) return document
        document.without(command.captionId)
    }

    is EditorCommand.Insert -> {
        val at = command.atMs.coerceIn(0, document.durationMs)
        val previous = document.captions.lastOrNull { it.startMs <= at }
        val next = document.captions.firstOrNull { it.startMs > at }
        val earliest = (previous?.endMs ?: 0L) + 1
        val latest = ((next?.startMs ?: document.durationMs) - 1).coerceAtLeast(earliest)
        val start = at.coerceIn(earliest, latest)
        val endCeiling = maxOf(latest, start + MIN_CAPTION_DURATION_MS)
        val end = (start + INSERT_DEFAULT_DURATION_MS).coerceIn(start + MIN_CAPTION_DURATION_MS, endCeiling)
        val caption = Caption(
            id = makeId("insert:$start:${document.captions.size}"),
            projectId = document.projectId,
            index = document.captions.size,
            text = command.text,
            startMs = start,
            endMs = end,
            // A cue the user typed has no provider confidence to report.
            confidence = null,
            updatedAtEpochMs = 0L,
        )
        document.plus(caption)
    }

    is EditorCommand.RetimeToTap -> {
        val caption = document.caption(command.captionId) ?: return document
        val start = command.tapMs.coerceIn(0, (document.durationMs - MIN_CAPTION_DURATION_MS).coerceAtLeast(0))
        val end = (start + caption.durationMs.coerceAtLeast(MIN_CAPTION_DURATION_MS))
            .coerceAtMost(maxOf(document.durationMs, start + MIN_CAPTION_DURATION_MS))
        if (caption.startMs == start && caption.endMs == end) return document
        document.withCaption(caption.copy(startMs = start, endMs = end))
    }
}

/** Default length of a freshly inserted caption, in milliseconds. */
const val INSERT_DEFAULT_DURATION_MS = 1_500L

private fun splitCaption(
    document: EditorDocument,
    command: EditorCommand.Split,
    makeId: (String) -> String,
): EditorDocument {
    val caption = document.caption(command.captionId) ?: return document
    val words = caption.words.sortedBy { it.index }

    if (caption.durationMs < MIN_CAPTION_DURATION_MS * 2) return document
    val boundary: Long = when {
        command.atWordIndex != null -> {
            val index = command.atWordIndex.coerceIn(1, words.size - 1)
            words.getOrNull(index)?.startMs ?: return document
        }
        command.atMs != null -> command.atMs
        else -> caption.startMs + caption.durationMs / 2
    }.let { candidate ->
        val floor = caption.startMs + MIN_CAPTION_DURATION_MS
        val ceiling = maxOf(floor, caption.endMs - MIN_CAPTION_DURATION_MS)
        candidate.coerceIn(floor, ceiling)
    }

    if (boundary <= caption.startMs || boundary >= caption.endMs) return document

    val headWords: List<Word>
    val tailWords: List<Word>
    val headText: String
    val tailText: String

    if (words.size >= 2) {
        val index = words.indexOfFirst { it.startMs >= boundary }.let { if (it <= 0) 1 else it }
        headWords = words.subList(0, index).map { it.copy(captionId = caption.id) }
        tailWords = words.subList(index, words.size).map { it.copy(captionId = caption.id) }
        headText = headWords.joinToString(" ") { it.text }
        tailText = tailWords.joinToString(" ") { it.text }
    } else {
        val ratio = (boundary - caption.startMs).toFloat() / caption.durationMs.coerceAtLeast(1)
        val cut = (caption.text.length * ratio).toInt().coerceIn(1, (caption.text.length - 1).coerceAtLeast(1))
        headText = caption.text.take(cut).trim()
        tailText = caption.text.drop(cut).trim()
        headWords = emptyList()
        tailWords = emptyList()
        if (headText.isEmpty() || tailText.isEmpty()) return document
    }

    val tail = caption.copy(
        id = makeId("split:${caption.id}:$boundary"),
        startMs = boundary,
        endMs = caption.endMs,
        text = tailText,
        words = tailWords,
        translation = null,
        flags = caption.flags - CaptionFlag.OVERLAP,
    )
    val head = caption.copy(
        endMs = boundary,
        text = headText,
        words = headWords,
        translation = null,
        flags = caption.flags - CaptionFlag.OVERLAP,
    )

    return document.withCaptions(document.captions + tail).withCaption(head)
}

private fun joinText(first: String, second: String): String = when {
    first.isBlank() -> second
    second.isBlank() -> first
    else -> "$first $second"
}
