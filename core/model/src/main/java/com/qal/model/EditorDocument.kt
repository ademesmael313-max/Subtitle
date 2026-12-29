package com.qal.model

/**
 * An immutable snapshot of a project's captions.
 *
 * The editor owns one of these at a time. Every edit produces a new document,
 * which is what makes undo/redo a stack of documents rather than a pile of
 * inverse operations, and what makes autosave a single `save(document)` call.
 * Captions are always kept sorted by start time so the UI never has to sort.
 */
data class EditorDocument(
    val projectId: String,
    val durationMs: Long,
    val captions: List<Caption>,
) {
    val captionCount: Int get() = captions.size

    val isEmpty: Boolean get() = captions.isEmpty()

    fun caption(id: String): Caption? = captions.firstOrNull { it.id == id }

    fun indexOf(id: String): Int = captions.indexOfFirst { it.id == id }

    fun nextAfter(id: String): Caption? {
        val index = indexOf(id)
        return if (index >= 0 && index + 1 < captions.size) captions[index + 1] else null
    }

    fun withCaption(updated: Caption): EditorDocument =
        copy(captions = sorted(captions.map { if (it.id == updated.id) updated else it }))

    fun withCaptions(replacement: List<Caption>): EditorDocument =
        copy(captions = sorted(replacement))

    fun without(id: String): EditorDocument = copy(captions = captions.filterNot { it.id == id })

    fun plus(caption: Caption): EditorDocument = copy(captions = sorted(captions + caption))

    /** Captions that overlap the playhead, in stack order (later edits first). */
    fun activeAt(ms: Long): List<Caption> = captions.filter { it.startMs <= ms && ms < it.endMs }

    fun captionAt(ms: Long): Caption? = activeAt(ms).lastOrNull()

    /** The caption whose span contains [ms], or the nearest one if there is none. */
    fun nearestTo(ms: Long): Caption? =
        captionAt(ms) ?: captions.minByOrNull { kotlin.math.abs(it.startMs - ms) }

    val totalCharacters: Int get() = captions.sumOf { it.text.length }

    companion object {
        fun of(projectId: String, durationMs: Long, captions: List<Caption>): EditorDocument =
            EditorDocument(projectId, durationMs, sorted(captions))

        fun empty(projectId: String, durationMs: Long): EditorDocument =
            EditorDocument(projectId, durationMs, emptyList())

        private fun sorted(captions: List<Caption>): List<Caption> =
            captions.sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.id }))
    }
}
