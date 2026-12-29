package com.qal.model

/**
 * Undo/redo over immutable documents.
 *
 * Two details matter in a caption editor:
 *
 * 1. **Coalescing.** Typing a sentence must not create forty undo steps. Edits
 *    that share a coalescing key (see [EditorCommand.coalesceKey]) replace the
 *    previous step instead of pushing a new one, so one undo restores the text
 *    before the burst started.
 * 2. **Bounded.** The stack holds the last [limit] documents, which is plenty for
 *    an editing session and keeps memory flat on a 3-minute clip.
 */
class EditorHistory(
    initial: EditorDocument,
    private val limit: Int = 60,
) {
    var current: EditorDocument = initial
        private set

    private val undoStack = ArrayDeque<EditorDocument>()
    private val redoStack = ArrayDeque<EditorDocument>()
    private var lastCoalesceKey: String? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    val undoDepth: Int get() = undoStack.size
    val redoDepth: Int get() = redoStack.size

    /**
     * Applies [command]. Returns `true` when the document actually changed, which
     * is what the autosave layer listens for.
     */
    fun apply(command: EditorCommand): Boolean {
        val next = applyEditorCommand(current, command)
        if (next === current) return false

        val key = command.coalesceKey
        if (key != null && key == lastCoalesceKey && undoStack.isNotEmpty()) {
            undoStack[undoStack.lastIndex] = current
        } else {
            undoStack.addLast(current)
            while (undoStack.size > limit) undoStack.removeFirst()
        }
        redoStack.clear()
        lastCoalesceKey = key
        current = next
        return true
    }

    fun undo(): EditorDocument? {
        if (!canUndo) return null
        redoStack.addLast(current)
        current = undoStack.removeLast()
        lastCoalesceKey = null
        return current
    }

    fun redo(): EditorDocument? {
        if (!canRedo) return null
        undoStack.addLast(current)
        current = redoStack.removeLast()
        lastCoalesceKey = null
        return current
    }

    /** Drops history and starts again from a document loaded from storage. */
    fun reset(document: EditorDocument) {
        current = document
        undoStack.clear()
        redoStack.clear()
        lastCoalesceKey = null
    }

    fun snapshot(): EditorSnapshot = EditorSnapshot(
        document = current,
        canUndo = canUndo,
        canRedo = canRedo,
        undoDepth = undoStack.size,
        redoDepth = redoStack.size,
    )
}

data class EditorSnapshot(
    val document: EditorDocument,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val undoDepth: Int,
    val redoDepth: Int,
)
