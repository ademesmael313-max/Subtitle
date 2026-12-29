package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorCommandTest {

    private fun document(vararg captions: Caption, durationMs: Long = 30_000): EditorDocument =
        EditorDocument.of("p1", durationMs, captions.toList())

    private fun caption(
        id: String,
        text: String,
        startMs: Long,
        endMs: Long,
        words: List<Word> = emptyList(),
    ) = Caption(id = id, projectId = "p1", text = text, startMs = startMs, endMs = endMs, confidence = 0.9f, words = words)

    private fun wordsOf(captionId: String, vararg items: Triple<String, Long, Long>) = items.mapIndexed { index, (text, start, end) ->
        Word(id = "$captionId-w$index", captionId = captionId, text = text, startMs = start, endMs = end, index = index)
    }

    @Test
    fun `split at a word boundary produces two captions that tile the original span`() {
        val original = caption(
            "c1",
            "one two three four",
            1_000,
            5_000,
            wordsOf("c1", Triple("one", 1_000, 2_000), Triple("two", 2_000, 3_000), Triple("three", 3_000, 4_000), Triple("four", 4_000, 5_000)),
        )
        val result = applyEditorCommand(document(original), EditorCommand.Split("c1", atWordIndex = 2))

        assertEquals(2, result.captionCount)
        val head = result.captions.first()
        val tail = result.captions.last()
        assertEquals("one two", head.text)
        assertEquals("three four", tail.text)
        assertEquals(1_000, head.startMs)
        assertEquals(3_000, head.endMs)
        assertEquals(3_000, tail.startMs)
        assertEquals(5_000, tail.endMs)
        assertEquals(listOf("one", "two"), head.words.map { it.text })
        assertEquals(listOf("three", "four"), tail.words.map { it.text })
        assertTrue(head.words.all { it.captionId == head.id })
    }

    @Test
    fun `split without word timings falls back to a proportional text cut`() {
        val original = caption("c1", "abcdefgh", 0, 4_000)
        val result = applyEditorCommand(document(original), EditorCommand.Split("c1", atMs = 2_000))

        assertEquals(2, result.captionCount)
        assertEquals("abcd", result.captions[0].text)
        assertEquals("efgh", result.captions[1].text)
        assertEquals(2_000, result.captions[0].endMs)
    }

    @Test
    fun `split is refused when the caption is too short to halve`() {
        val original = caption("c1", "hi", 0, 200)
        val document = document(original)
        val result = applyEditorCommand(document, EditorCommand.Split("c1"))

        assertSame(document, result)
    }

    @Test
    fun `merge joins the next caption and spans both`() {
        val first = caption("c1", "hello", 0, 1_000)
        val second = caption("c2", "world", 1_000, 2_500)
        val result = applyEditorCommand(document(first, second), EditorCommand.MergeWithNext("c1"))

        assertEquals(1, result.captionCount)
        val merged = result.captions.single()
        assertEquals("hello world", merged.text)
        assertEquals(0, merged.startMs)
        assertEquals(2_500, merged.endMs)
    }

    @Test
    fun `merge on the last caption is a no-op`() {
        val only = caption("c1", "hello", 0, 1_000)
        val document = document(only)
        assertSame(document, applyEditorCommand(document, EditorCommand.MergeWithNext("c1")))
    }

    @Test
    fun `delete removes exactly the targeted caption`() {
        val result = applyEditorCommand(
            document(caption("c1", "a", 0, 1_000), caption("c2", "b", 1_000, 2_000)),
            EditorCommand.Delete("c1"),
        )
        assertEquals(listOf("c2"), result.captions.map { it.id })
    }

    @Test
    fun `insert lands inside the gap and never overlaps a neighbour`() {
        val document = document(
            caption("c1", "a", 0, 1_000),
            caption("c2", "b", 6_000, 7_000),
        )
        val result = applyEditorCommand(document, EditorCommand.Insert(atMs = 3_000, text = "new"))

        val inserted = result.captions.first { it.id != "c1" && it.id != "c2" }
        assertEquals("new", inserted.text)
        assertTrue(inserted.startMs >= 1_000)
        assertTrue(inserted.endMs <= 6_000)
        assertTrue(inserted.durationMs >= MIN_CAPTION_DURATION_MS)
    }

    @Test
    fun `tap to retime keeps the duration and moves the start`() {
        val original = caption("c1", "hello", 1_000, 3_000)
        val result = applyEditorCommand(document(original), EditorCommand.RetimeToTap("c1", tapMs = 5_000))

        val updated = result.caption("c1")!!
        assertEquals(5_000, updated.startMs)
        assertEquals(7_000, updated.endMs)
        assertEquals(2_000, updated.durationMs)
    }

    @Test
    fun `tap to retime never runs past the end of the clip`() {
        val original = caption("c1", "hello", 1_000, 3_000)
        val result = applyEditorCommand(
            document(original, durationMs = 6_000),
            EditorCommand.RetimeToTap("c1", tapMs = 5_900),
        )
        val updated = result.caption("c1")!!
        assertTrue(updated.endMs <= 6_000)
        assertTrue(updated.durationMs >= MIN_CAPTION_DURATION_MS)
    }

    @Test
    fun `timing edits are clamped into the clip`() {
        val original = caption("c1", "hello", 1_000, 3_000)
        val result = applyEditorCommand(
            document(original, durationMs = 10_000),
            EditorCommand.SetTiming("c1", startMs = -500, endMs = 99_000),
        )
        val updated = result.caption("c1")!!
        assertEquals(0, updated.startMs)
        assertEquals(10_000, updated.endMs)
    }

    @Test
    fun `commands on unknown captions are no-ops`() {
        val document = document(caption("c1", "a", 0, 1_000))
        assertSame(document, applyEditorCommand(document, EditorCommand.SetText("missing", "x")))
        assertSame(document, applyEditorCommand(document, EditorCommand.Delete("missing")))
        assertSame(document, applyEditorCommand(document, EditorCommand.Split("missing")))
    }

    @Test
    fun `documents stay sorted after every edit`() {
        var document = document(
            caption("c2", "b", 3_000, 4_000),
            caption("c1", "a", 0, 1_000),
        )
        document = applyEditorCommand(document, EditorCommand.Insert(atMs = 1_500))
        document = applyEditorCommand(document, EditorCommand.SetTiming(document.captions.first().id, 5_000, 6_000))

        val starts = document.captions.map { it.startMs }
        assertEquals(starts.sorted(), starts)
        assertNotNull(document.captionAt(5_500))
        assertNull(document.captionAt(9_000))
    }
}
