package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule these tests exist to protect: **never corrupt**.
 *
 * A transliteration that produces the wrong Fidel syllable is worse than leaving
 * the word in Latin script, because the reader cannot tell it is wrong — they just
 * see nonsense and blame the app. So an untransliterable word must survive
 * untouched, and the tests below assert that as loudly as they assert success.
 */
class TransliterationTest {

    @Test
    fun `a known loanword is converted`() {
        assertEquals("ዋይፋይ", Transliteration.transliterateLatinWords("wifi"))
    }

    @Test
    fun `loanwords inside a sentence are converted and the rest is untouched`() {
        // "እንደምን" is genuine Amharic and must survive exactly, punctuation and all.
        val input = "wifi ይህ በእንደምን ይሄዳል"

        val output = Transliteration.transliterateLatinWords(input)

        assertEquals("ዋይፋይ ይህ በእንደምን ይሄዳል", output)
    }

    @Test
    fun `an unknown word is returned unchanged rather than half translated`() {
        // "qqq" has no entry in either table. A partial conversion here would look
        // authoritative and be wrong, so the whole word must survive.
        val unknown = "qqzzx"
        assertEquals(unknown, Transliteration.transliterateLatinWords(unknown))
        assertNull(Transliteration.transliterateWord(unknown))
    }

    @Test
    fun `a word that starts transliterable but is not stays whole`() {
        // "b" alone maps to a syllable, but the rest does not. Converting the first
        // two characters and abandoning the remainder would be corruption.
        assertNull(Transliteration.transliterateWord("bq"))
    }

    @Test
    fun `existing Ethiopic text is never modified`() {
        val ethiopic = "እንደምን አለህ እና ምን ይበላሽ ትፈልጋለህ"

        assertEquals(ethiopic, Transliteration.transliterateLatinWords(ethiopic))
        assertFalse(Transliteration.hasLatinWords(ethiopic))
    }

    @Test
    fun `digits and punctuation survive`() {
        assertEquals("ኦኬ 2026, ባስ!", Transliteration.transliterateLatinWords("ok 2026, bus!"))
    }

    @Test
    fun `hasLatinWords detects mixed content`() {
        assertTrue(Transliteration.hasLatinWords("እንደምን market ነው"))
        assertFalse(Transliteration.hasLatinWords("እንደምን ነው"))
        assertFalse(Transliteration.hasLatinWords(""))
    }

    @Test
    fun `a single known syllable pair is converted`() {
        // "ba" is in the syllable table, so it converts rather than surviving.
        assertEquals("ባ", Transliteration.transliterateWord("ba"))
    }

    @Test
    fun `matching is case insensitive but the whole word rule still holds`() {
        assertEquals("ዋይፋይ", Transliteration.transliterateLatinWords("WiFi"))
        assertEquals("ዋይፋይ", Transliteration.transliterateLatinWords("WIFI"))
    }

    @Test
    fun `an empty word is refused`() {
        assertNull(Transliteration.transliterateWord(""))
        assertEquals("", Transliteration.transliterateLatinWords(""))
    }

    @Test
    fun `a hyphenated word is handled as one token or not at all`() {
        // "ok-ok" is not in the table. Either the whole token survives or nothing
        // is written; a half-converted hyphenated word would read as two errors.
        val output = Transliteration.transliterateLatinWords("ok-ok")

        assertEquals("ok-ok", output)
    }

    @Test
    fun `the output never contains a replacement character`() {
        // A U+FFFD in output means a syllable was fabricated rather than looked up.
        val samples = listOf("hello world", "zzz", "እንደምን ነው", "ok", "bq", "market and wifi")

        samples.forEach { sample ->
            val output = Transliteration.transliterateLatinWords(sample)
            assertFalse("replacement character leaked into: $output", output.contains('\uFFFD'))
        }
    }
}
