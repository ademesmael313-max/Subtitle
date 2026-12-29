package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WarningsTest {

    private fun caption(id: String, text: String, startMs: Long, endMs: Long) =
        Caption(id = id, text = text, startMs = startMs, endMs = endMs, confidence = 0.9f)

    @Test
    fun `a caption starting before the previous one ends is an overlap`() {
        val warnings = listOf(
            caption("c1", "one", 0, 2_000),
            caption("c2", "two", 1_500, 3_000),
        ).warnings(ScriptLimits.LATIN)

        val overlap = warnings.single { it.kind == WarningKind.OVERLAP }
        assertEquals("c2", overlap.captionId)
    }

    @Test
    fun `a tiny overlap inside the tolerance is allowed`() {
        val warnings = listOf(
            caption("c1", "one", 0, 2_000),
            caption("c2", "two", 1_990, 3_000),
        ).warnings(ScriptLimits.LATIN)

        assertTrue(warnings.none { it.kind == WarningKind.OVERLAP })
    }

    @Test
    fun `dense text raises a reading speed warning`() {
        val warnings = listOf(caption("c1", "a".repeat(60), 0, 1_000)).warnings(ScriptLimits.LATIN)

        val fast = warnings.single { it.kind == WarningKind.TOO_FAST }
        assertEquals("c1", fast.captionId)
        assertTrue(fast.measured > fast.limit)
    }

    @Test
    fun `long text raises a length warning`() {
        val warnings = listOf(caption("c1", "a".repeat(80), 0, 8_000)).warnings(ScriptLimits.LATIN)

        val long = warnings.single { it.kind == WarningKind.TOO_LONG }
        assertEquals(64f, long.limit)
    }

    @Test
    fun `ethiopic limits are stricter than latin ones`() {
        assertTrue(ScriptLimits.ETHIOPIC.maxCharsPerSecond < ScriptLimits.LATIN.maxCharsPerSecond)
        assertTrue(ScriptLimits.ETHIOPIC.maxCharsPerLine < ScriptLimits.LATIN.maxCharsPerLine)
        assertEquals(ScriptLimits.ETHIOPIC, ScriptLimits.forLanguage(LanguageTag.AMHARIC))
        assertEquals(ScriptLimits.ETHIOPIC, ScriptLimits.forLanguage(LanguageTag.TIGRINYA))
        assertEquals(ScriptLimits.LATIN, ScriptLimits.forLanguage(LanguageTag.ENGLISH))
        assertEquals(ScriptLimits.LATIN, ScriptLimits.forLanguage(LanguageTag.AFAN_AOROMO))
        assertEquals(ScriptLimits.LATIN, ScriptLimits.forLanguage(LanguageTag.SOMALI))
    }

    @Test
    fun `the same text warns in amharic but not in english`() {
        val captions = listOf(caption("c1", "a".repeat(40), 0, 2_000))
        assertTrue(captions.warnings(ScriptLimits.ETHIOPIC).any { it.kind == WarningKind.TOO_FAST })
        assertTrue(captions.warnings(ScriptLimits.LATIN).none { it.kind == WarningKind.TOO_FAST })
    }

    @Test
    fun `warnings map onto the timeline flags`() {
        val flags = listOf(
            caption("c1", "a".repeat(80), 0, 1_000),
            caption("c2", "b", 500, 2_000),
        ).warnings(ScriptLimits.LATIN).toFlags()

        assertTrue(flags.getValue("c2").contains(CaptionFlag.OVERLAP))
        assertTrue(flags.getValue("c1").contains(CaptionFlag.TOO_FAST))
        assertTrue(flags.getValue("c1").contains(CaptionFlag.TOO_LONG))
    }

    @Test
    fun `warnings are reported in document order`() {
        val warnings = listOf(
            caption("c3", "c", 5_000, 6_000),
            caption("c1", "a".repeat(80), 0, 1_000),
            caption("c2", "b", 4_000, 5_500),
        ).warnings(ScriptLimits.LATIN)

        val order = warnings.map { it.captionId }
        assertEquals(order.sorted(), order)
    }
}
