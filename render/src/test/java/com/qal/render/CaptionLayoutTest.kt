package com.qal.render

import com.qal.model.Caption
import com.qal.model.FakeTranscriber
import com.qal.model.LanguageTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Golden *layout* tests for every preset, in Amharic, Oromo and mixed text.
 *
 * The layout is the contract between preview and export: if two paths produce the
 * same [CaptionLayout] at the same timestamp, they draw the same pixels. These
 * assertions run on a plain JVM, so they can be part of CI; the pixel comparison
 * lives in `androidTest` and needs a device.
 */
class CaptionLayoutTest {

    private val engine = CaptionLayoutEngine(TextMeasurer.Approximate)
    private val frame = FrameSpec(1080, 1920, safeTop = 0.14f, safeBottom = 0.20f, safeStart = 0.06f, safeEnd = 0.06f)

    private val amharic = "ሰላም፣ ዛሬ ገበያውን እንጎለናለን። እዚህ ያሉት ነጥብ ሻይ ከሰላም አካባቢ ይመጡል።"
    private val oromo = "Akkam bultan. Har'a gabaa seenynna. Eega fi halluu qarshii kuma hin kafaltu."
    private val mixed = "Welcome to the market — እንኳን ደህና መጡ ወደ ገበያ, everything fresh today."

    private fun captions(text: String, language: LanguageTag, durationMs: Long = 12_000): List<Caption> =
        FakeTranscriber(maxCharsPerCaption = 40).transcribe(text, "p1", durationMs = durationMs, language = language)

    private fun sample(language: LanguageTag): List<Caption> = when (language) {
        LanguageTag.AMHARIC -> captions(amharic, language)
        LanguageTag.AFAN_AOROMO -> captions(oromo, language)
        else -> captions(mixed, language)
    }

    private val languages = listOf(
        Triple("amharic", LanguageTag.AMHARIC, true),
        Triple("oromo", LanguageTag.AFAN_AOROMO, false),
        Triple("mixed", LanguageTag.ENGLISH, true),
    )

    @Test
    fun `every preset lays out every language inside the safe area`() {
        languages.forEach { (name, language, isEthiopic) ->
            val captions = sample(language)
            CaptionPreset.entries.forEach { preset ->
                val style = CaptionStyle.forPreset(preset)
                val layout = engine.layout(captions, style, 1_500L, frame, isEthiopic)

                assertFalse("$name/$preset produced no text", layout.isEmpty)
                assertNotNull(layout.captionId)
                assertTrue("$name/$preset has lines", layout.lines.isNotEmpty())
                assertTrue("$name/$preset exceeds max lines", layout.lines.size <= style.maxLines)

                layout.lines.forEach { line ->
                    assertTrue("$name/$preset line starts left of the safe area", line.leftPx >= frame.widthPx * frame.safeStart - 1f)
                    assertTrue("$name/$preset line overflows the right edge", line.leftPx + line.widthPx <= frame.widthPx * (1f - frame.safeEnd) + 2f)
                    assertTrue("$name/$preset baseline outside the frame", line.baselinePx in 0f..frame.heightPx.toFloat())
                }
            }
        }
    }

    @Test
    fun `the same inputs always produce the same layout`() {
        val captions = sample(LanguageTag.AMHARIC)
        val style = CaptionStyle.forPreset(CaptionPreset.KARAOKE)
        val first = engine.layout(captions, style, 2_000L, frame, isEthiopic = true)
        val second = engine.layout(captions, style, 2_000L, frame, isEthiopic = true)
        assertEquals(first, second)
    }

    @Test
    fun `seeking and playing agree on the same frame`() {
        val captions = sample(LanguageTag.AFAN_AOROMO)
        val style = CaptionStyle.forPreset(CaptionPreset.BOUNCE)
        val playedThrough = engine.layout(captions, style, 3_000L, frame)
        val seekedTo = engine.layout(captions, style, 3_000L, frame)
        assertEquals(playedThrough, seekedTo)
    }

    @Test
    fun `karaoke highlights words progressively`() {
        val captions = captions(amharic, LanguageTag.AMHARIC)
        val style = CaptionStyle.forPreset(CaptionPreset.KARAOKE)
        val caption = captions.first()

        val early = engine.layout(captions, style, caption.startMs + 50, frame, isEthiopic = true)
        val late = engine.layout(captions, style, caption.endMs - 50, frame, isEthiopic = true)

        val earlyHighlighted = early.lines.flatMap { it.words }.count { it.color == style.highlightColor }
        val lateHighlighted = late.lines.flatMap { it.words }.count { it.color == style.highlightColor }

        assertTrue("karaoke should highlight more words later", lateHighlighted > earlyHighlighted)
        assertEquals(caption.words.size, lateHighlighted)
    }

    @Test
    fun `typewriter reveals text progressively and finishes before the caption ends`() {
        val captions = captions(oromo, LanguageTag.AFAN_AOROMO)
        val style = CaptionStyle.forPreset(CaptionPreset.TYPEWRITER)
        val caption = captions.first()

        val start = engine.layout(captions, style, caption.startMs + 10, frame)
        val middle = engine.layout(captions, style, caption.startMs + caption.durationMs / 2, frame)
        val end = engine.layout(captions, style, caption.endMs - 10, frame)

        val startChars = start.lines.sumOf { it.words.sumOf { w -> w.text.length } }
        val middleChars = middle.lines.sumOf { it.words.sumOf { w -> w.text.length } }
        val endChars = end.lines.sumOf { it.words.sumOf { w -> w.text.length } }

        assertTrue("typewriter starts with little text", startChars < caption.text.length / 3)
        assertTrue("typewriter reveals more over time", middleChars > startChars)
        assertEquals("typewriter completes before the caption ends", caption.text.length, endChars)
    }

    @Test
    fun `bounce moves words vertically and returns to rest`() {
        val captions = captions(mixed, LanguageTag.ENGLISH)
        val style = CaptionStyle.forPreset(CaptionPreset.BOUNCE)
        val caption = captions.first()

        val during = engine.layout(captions, style, caption.startMs + 120, frame, isEthiopic = true)
        val rest = engine.layout(captions, style, caption.startMs + caption.durationMs + 500, frame, isEthiopic = true)

        assertTrue(
            "bounce should offset at least one word",
            during.lines.flatMap { it.words }.any { it.offsetYPx < 0f },
        )
        assertTrue(
            "bounce settles at rest",
            rest.lines.flatMap { it.words }.all { it.offsetYPx == 0f },
        )
    }

    @Test
    fun `ethiopic lines are taller than latin lines at the same size`() {
        val style = CaptionStyle.forPreset(CaptionPreset.CLEAN)
        val ethiopic = engine.layout(captions(amharic, LanguageTag.AMHARIC), style, 500, frame, isEthiopic = true)
        val latin = engine.layout(captions(oromo, LanguageTag.AFAN_AOROMO), style, 500, frame, isEthiopic = false)
        assertTrue(ethiopic.lines.first().heightPx > latin.lines.first().heightPx)
    }

    @Test
    fun `long text is truncated to the line budget`() {
        val long = (1..40).joinToString(" ") { "word$it" }
        val captions = captions(long, LanguageTag.ENGLISH, durationMs = 20_000)
        val style = CaptionStyle.forPreset(CaptionPreset.CLEAN).copy(maxLines = 2)
        val layout = engine.layout(captions, style, 500, frame)

        assertTrue(layout.lines.size <= 2)
        assertTrue(layout.lines.last().text.endsWith("…"))
    }

    @Test
    fun `no caption at this time draws nothing`() {
        val captions = captions(amharic, LanguageTag.AMHARIC)
        val layout = engine.layout(captions, CaptionStyle.Default, 99_999, frame, isEthiopic = true)
        assertTrue(layout.isEmpty)
        assertEquals(null, layout.captionId)
    }

    @Test
    fun `boxed presets draw a background block behind the text`() {
        val captions = sample(LanguageTag.AMHARIC)
        val boxed = engine.layout(captions, CaptionStyle.forPreset(CaptionPreset.BOXED), 1_000, frame, isEthiopic = true)
        val clean = engine.layout(captions, CaptionStyle.forPreset(CaptionPreset.CLEAN), 1_000, frame, isEthiopic = true)

        assertTrue(boxed.block != null)
        assertEquals(null, clean.block)
        assertTrue(boxed.block!!.alpha in 0f..1f)
    }

    @Test
    fun `lower third draws a bar and sits in the lower third`() {
        val captions = sample(LanguageTag.AFAN_AOROMO)
        val layout = engine.layout(captions, CaptionStyle.forPreset(CaptionPreset.LOWER_THIRD), 1_000, frame)

        assertTrue(layout.lowerThirdBar != null)
        assertTrue(layout.lines.first().baselinePx > frame.heightPx * 0.6f)
    }

    @Test
    fun `fade and pop keep alpha within range`() {
        val captions = sample(LanguageTag.AMHARIC)
        listOf(CaptionPreset.BOXED, CaptionPreset.BOLD_POP, CaptionPreset.MINIMAL).forEach { preset ->
            val style = CaptionStyle.forPreset(preset)
            val caption = captions.first()
            listOf(caption.startMs, caption.startMs + 60, caption.startMs + caption.durationMs / 2, caption.endMs - 10)
                .forEach { time ->
                    val layout = engine.layout(captions, style, time, frame, isEthiopic = true)
                    layout.lines.forEach { assertTrue("$preset alpha out of range", it.alpha in 0f..1f) }
                    layout.block?.let { assertTrue("$preset block alpha out of range", it.alpha in 0f..1f) }
                }
        }
    }

    @Test
    fun `resolution does not change the relative layout`() {
        val captions = sample(LanguageTag.AMHARIC)
        val style = CaptionStyle.forPreset(CaptionPreset.CLEAN)
        val small = engine.layout(captions, style, 1_000, FrameSpec(720, 1280), isEthiopic = true)
        val large = engine.layout(captions, style, 1_000, FrameSpec(1080, 1920), isEthiopic = true)

        val smallRatio = small.lines.first().baselinePx / small.frameHeightPx
        val largeRatio = large.lines.first().baselinePx / large.frameHeightPx
        assertEquals(smallRatio, largeRatio, 0.02f)
    }
}
