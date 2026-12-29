package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorHistoryTest {

    private fun initial(): EditorDocument = EditorDocument.of(
        "p1",
        20_000,
        listOf(Caption("c1", projectId = "p1", text = "hello", startMs = 0, endMs = 1_000, confidence = 0.9f)),
    )

    @Test
    fun `undo restores the previous document and redo reapplies it`() {
        val history = EditorHistory(initial())
        assertTrue(history.apply(EditorCommand.SetText("c1", "hello there")))
        assertEquals("hello there", history.current.caption("c1")!!.text)

        val undone = history.undo()
        assertEquals("hello", undone!!.caption("c1")!!.text)
        assertFalse(history.canUndo)

        val redone = history.redo()
        assertEquals("hello there", redone!!.caption("c1")!!.text)
        assertFalse(history.canRedo)
    }

    @Test
    fun `undo with nothing to undo returns null and keeps the document`() {
        val history = EditorHistory(initial())
        assertNull(history.undo())
        assertNull(history.redo())
        assertEquals("hello", history.current.caption("c1")!!.text)
    }

    @Test
    fun `a burst of typing collapses into a single undo step`() {
        val history = EditorHistory(initial())
        val words = listOf("h", "he", "hel", "hell", "hello", "hello ")
        words.forEach { history.apply(EditorCommand.SetText("c1", it)) }

        assertEquals(1, history.undoDepth)
        assertEquals("hello ", history.current.caption("c1")!!.text)
        history.undo()
        assertEquals("hello", history.current.caption("c1")!!.text)
    }

    @Test
    fun `a different kind of edit breaks the coalescing run`() {
        val history = EditorHistory(initial())
        history.apply(EditorCommand.SetText("c1", "one"))
        history.apply(EditorCommand.SetTiming("c1", 500, 1_500))
        history.apply(EditorCommand.SetText("c1", "two"))

        assertEquals(3, history.undoDepth)
        history.undo()
        assertEquals("one", history.current.caption("c1")!!.text)
    }

    @Test
    fun `a new edit clears the redo stack`() {
        val history = EditorHistory(initial())
        history.apply(EditorCommand.SetText("c1", "first"))
        history.undo()
        assertTrue(history.canRedo)

        history.apply(EditorCommand.SetText("c1", "second"))
        assertFalse(history.canRedo)
    }

    @Test
    fun `no-op commands do not grow the undo stack`() {
        val history = EditorHistory(initial())
        val changed = history.apply(EditorCommand.SetText("c1", "hello"))
        assertFalse(changed)
        assertEquals(0, history.undoDepth)
    }

    @Test
    fun `history is bounded`() {
        val history = EditorHistory(initial(), limit = 3)
        repeat(6) { history.apply(EditorCommand.SetText("c1", "v$it")) }
        assertEquals(3, history.undoDepth)

        repeat(3) { history.undo() }
        assertFalse(history.canUndo)
    }

    @Test
    fun `reset drops history when a document is reloaded from storage`() {
        val history = EditorHistory(initial())
        history.apply(EditorCommand.SetText("c1", "edited"))
        history.reset(EditorDocument.of("p1", 20_000, emptyList()))

        assertTrue(history.current.isEmpty)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun `snapshot exposes the state the UI needs`() {
        val history = EditorHistory(initial())
        history.apply(EditorCommand.Delete("c1"))
        val snapshot = history.snapshot()
        assertSame(history.current, snapshot.document)
        assertTrue(snapshot.canUndo)
        assertFalse(snapshot.canRedo)
        assertEquals(1, snapshot.undoDepth)
    }
}
