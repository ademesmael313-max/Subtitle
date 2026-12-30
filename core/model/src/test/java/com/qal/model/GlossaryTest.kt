package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule these tests exist to protect: **a bulk pass must never undo a
 * deliberate correction.** The most expensive bug a "fix all" feature can have is
 * silently overwriting the one caption the user fixed by hand.
 */
class GlossaryTest {

    private fun caption(id: String, text: String, flags: Set<CaptionFlag> = emptySet()): Caption =
        Caption(
            id = id,
            projectId = "p1",
            index = 0,
            text = text,
            startMs = 0,
            endMs = 2_000,
            confidence = null,
            flags = flags,
        )

    private fun document(vararg captions: Caption): EditorDocument =
        EditorDocument.of("p1", 10_000, captions.toList())

    private fun entry(wrong: String, right: String, caseSensitive: Boolean = false) =
        GlossaryEntry(id = "$wrong->$right", wrong = wrong, right = right, caseSensitive = caseSensitive)

    @Test
    fun `every occurrence in every caption is replaced`() {
        val doc = document(
            caption("c1", "I visited Addis yesterday"),
            caption("c2", "Addis is the capital"),
            caption("c3", "Nothing to fix here"),
        )

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        assertEquals(2, result.changedCaptionCount)
        assertEquals("I visited አዲስ yesterday", result.document.caption("c1")!!.text)
        assertEquals("አዲስ is the capital", result.document.caption("c2")!!.text)
        assertEquals("Nothing to fix here", result.document.caption("c3")!!.text)
    }

    @Test
    fun `a caption the user edited by hand is left alone`() {
        val doc = document(
            caption("c1", "Addis is nice", flags = setOf(CaptionFlag.MANUAL_EDIT)),
            caption("c2", "Addis again"),
        )

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        // The hand-edited caption keeps its text, including its error, because the
        // user's deliberate choice outranks the bulk operation.
        assertEquals("Addis is nice", result.document.caption("c1")!!.text)
        assertEquals("አዲስ again", result.document.caption("c2")!!.text)
        assertEquals(listOf("c1"), result.skippedManualEdits)
        assertEquals(1, result.changedCaptionCount)
    }

    @Test
    fun `the caller can opt out of protecting hand edits`() {
        val doc = document(caption("c1", "Addis", flags = setOf(CaptionFlag.MANUAL_EDIT)))

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")), preserveManualEdits = false)

        assertEquals("አዲስ", result.document.caption("c1")!!.text)
        assertTrue(result.skippedManualEdits.isEmpty())
    }

    @Test
    fun `a replacement never matches inside a longer word`() {
        val doc = document(caption("c1", "AddisAbaba is big and Addis is nice"))

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        // "AddisAbaba" is a different word and must survive untouched.
        assertEquals("AddisAbaba is big and አዲስ is nice", result.document.caption("c1")!!.text)
    }

    @Test
    fun `matching is case insensitive by default`() {
        val doc = document(caption("c1", "addis ADDIS Addis"))

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        assertEquals("አዲስ አዲስ አዲስ", result.document.caption("c1")!!.text)
    }

    @Test
    fun `a case sensitive entry only matches its own casing`() {
        val doc = document(caption("c1", "OK okay ok"))

        val result = Glossary.apply(doc, listOf(entry("OK", "ኦኬ", caseSensitive = true)))

        assertEquals("ኦኬ okay ok", result.document.caption("c1")!!.text)
    }

    @Test
    fun `punctuation does not prevent a match`() {
        val doc = document(caption("c1", "Hello, Addis. Yes, Addis!"))

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        assertEquals("Hello, አዲስ. Yes, አዲስ!", result.document.caption("c1")!!.text)
    }

    @Test
    fun `an entry that matches nothing is reported so it can be corrected`() {
        val doc = document(caption("c1", "Nothing matches here"))

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ"), entry("Wifi", "ዋይፋይ")))

        assertTrue(result.isNoOp)
        assertEquals(setOf("Addis->አዲስ", "Wifi->ዋይፋይ"), result.unmatchedEntries.toSet())
    }

    @Test
    fun `applying an empty glossary changes nothing`() {
        val doc = document(caption("c1", "Addis"))

        val result = Glossary.apply(doc, emptyList())

        assertTrue(result.isNoOp)
        assertEquals("Addis", result.document.caption("c1")!!.text)
    }

    @Test
    fun `the source document is never mutated`() {
        val doc = document(caption("c1", "Addis"))

        Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        // Undo works by restoring the previous document, so the input must survive.
        assertEquals("Addis", doc.caption("c1")!!.text)
    }

    @Test
    fun `changing the text clears a stale translation`() {
        val doc = document(caption("c1", "Addis", flags = setOf(CaptionFlag.STALE_TRANSLATION)))

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        // The spoken text moved, so the translation is no longer guaranteed to match.
        assertFalse(CaptionFlag.STALE_TRANSLATION in result.document.caption("c1")!!.flags)
    }

    @Test
    fun `each change records what it replaced`() {
        val doc = document(caption("c1", "Addis and Addis"))

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        val change = result.changes.single()
        assertEquals("c1", change.captionId)
        assertEquals("Addis and Addis", change.before)
        assertEquals("አዲስ and አዲስ", change.after)
        assertEquals("Addis->አዲስ", change.entryId)
    }

    @Test
    fun `several entries apply in one pass`() {
        val doc = document(caption("c1", "Addis wifi is good"))

        val result = Glossary.apply(
            doc,
            listOf(entry("Addis", "አዲስ"), entry("wifi", "ዋይፋይ")),
        )

        assertEquals("አዲስ ዋይፋይ is good", result.document.caption("c1")!!.text)
        assertEquals(2, result.changedCaptionCount)
    }

    @Test
    fun `an entry that changes nothing is rejected at construction`() {
        // A no-op entry is always a mistake: it either fixes nothing or was meant
        // to fix something else, and applying it silently hides that.
        assertThrows<IllegalArgumentException> { GlossaryEntry(id = "x", wrong = "same", right = "same") }
    }

    @Test
    fun `a blank entry is rejected at construction`() {
        assertThrows<IllegalArgumentException> { GlossaryEntry(id = "x", wrong = "", right = "anything") }
        assertThrows<IllegalArgumentException> { GlossaryEntry(id = "x", wrong = "anything", right = "") }
    }

    @Test
    fun `replacing does not touch word-level timings`() {
        // Fixing spelling is not re-timing: the word list must survive untouched.
        val original = caption("c1", "Addis", flags = emptySet()).copy(
            words = listOf(
                Word(id = "w1", captionId = "c1", text = "Addis", startMs = 0, endMs = 900, confidence = null, index = 0),
            ),
        )
        val doc = document(original)

        val result = Glossary.apply(doc, listOf(entry("Addis", "አዲስ")))

        val updated = result.document.caption("c1")!!
        assertEquals("አዲስ", updated.text)
        assertEquals(1, updated.words.size)
        assertEquals(900L, updated.words.single().endMs)
        assertNotEquals(original, updated)
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            if (t is T) return
            throw t
        }
        throw AssertionError("expected ${T::class.simpleName}")
    }
}
