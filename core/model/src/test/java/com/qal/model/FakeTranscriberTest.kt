package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeTranscriberTest {

    private val transcriber = FakeTranscriber(maxCharsPerCaption = 30)

    @Test
    fun `every word carries a timestamp inside its caption`() {
        val captions = transcriber.transcribe(
            text = "ሰላም ዛሬ ገበያውን እንጎለናለን እና ይህ የአ个村 አብሮ ገበያ ነው",
            projectId = "p1",
            durationMs = 9_000,
            language = LanguageTag.AMHARIC,
        )

        assertTrue(captions.isNotEmpty())
        captions.forEach { caption ->
            assertTrue(caption.words.isNotEmpty())
            caption.words.forEach { word ->
                assertTrue("word starts inside its caption", word.startMs >= caption.startMs)
                assertTrue("word ends inside its caption", word.endMs <= caption.endMs)
                assertTrue("word is not inverted", word.endMs >= word.startMs)
                assertEquals(caption.id, word.captionId)
            }
        }
    }

    @Test
    fun `captions tile the clip without gaps or overlaps`() {
        val captions = transcriber.transcribe(
            text = "one two three four five six seven eight nine ten eleven twelve",
            projectId = "p1",
            durationMs = 12_000,
            language = LanguageTag.ENGLISH,
        )

        assertEquals(0L, captions.first().startMs)
        assertEquals(12_000L, captions.last().endMs)
        captions.zipWithNext().forEach { (a, b) ->
            assertTrue("captions must not overlap", b.startMs >= a.endMs)
        }
    }

    @Test
    fun `word timings are monotonic and cover the whole caption`() {
        val caption = transcriber.transcribe(
            text = "the quick brown fox jumps over the lazy dog",
            projectId = "p1",
            durationMs = 5_000,
            language = LanguageTag.ENGLISH,
        ).first()

        val words = caption.words
        assertEquals(caption.startMs, words.first().startMs)
        assertEquals(caption.endMs, words.last().endMs)
        words.zipWithNext().forEach { (a, b) -> assertTrue(b.startMs >= a.endMs) }
    }

    @Test
    fun `the same input always produces the same timings`() {
        val first = transcriber.transcribe("hello world again", "p1", durationMs = 4_000, language = LanguageTag.ENGLISH)
        val second = transcriber.transcribe("hello world again", "p1", durationMs = 4_000, language = LanguageTag.ENGLISH)
        assertEquals(first.map { it.startMs to it.endMs }, second.map { it.startMs to it.endMs })
        assertEquals(first.first().confidence, second.first().confidence)
    }

    @Test
    fun `blank input produces no captions`() {
        assertTrue(transcriber.transcribe("   ", "p1", durationMs = 1_000, language = LanguageTag.ENGLISH).isEmpty())
        assertTrue(transcriber.transcribe("hello", "p1", durationMs = 0, language = LanguageTag.ENGLISH).isEmpty())
    }

    @Test
    fun `long text is chunked into readable captions`() {
        val text = (1..60).joinToString(" ") { "word$it" }
        val captions = transcriber.transcribe(text, "p1", durationMs = 60_000, language = LanguageTag.ENGLISH)
        assertTrue(captions.size > 1)
        assertTrue(captions.all { it.text.length <= 40 })
    }

    @Test
    fun `captions start at the requested offset`() {
        val captions = transcriber.transcribe("hello world", "p1", startMs = 2_000, durationMs = 4_000, language = LanguageTag.ENGLISH)
        assertEquals(2_000L, captions.first().startMs)
        assertTrue(captions.last().endMs <= 6_000)
    }
}
