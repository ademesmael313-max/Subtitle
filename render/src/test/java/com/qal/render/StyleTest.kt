package com.qal.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleTest {

    @Test
    fun `every preset has a distinct animation`() {
        val animations = CaptionPreset.entries.associate { it to CaptionStyle.forPreset(it).animation }
        assertEquals(AnimationKind.NONE, animations[CaptionPreset.CLEAN])
        assertEquals(AnimationKind.POP, animations[CaptionPreset.BOLD_POP])
        assertEquals(AnimationKind.KARAOKE, animations[CaptionPreset.KARAOKE])
        assertEquals(AnimationKind.FADE, animations[CaptionPreset.BOXED])
        assertEquals(AnimationKind.TYPEWRITER, animations[CaptionPreset.TYPEWRITER])
        assertEquals(AnimationKind.POP, animations[CaptionPreset.LOWER_THIRD])
        assertEquals(AnimationKind.BOUNCE, animations[CaptionPreset.BOUNCE])
        assertEquals(AnimationKind.FADE, animations[CaptionPreset.MINIMAL])
    }

    @Test
    fun `boxed and lower third presets draw a background`() {
        assertTrue(CaptionStyle.forPreset(CaptionPreset.BOXED).background.enabled)
        assertTrue(CaptionStyle.forPreset(CaptionPreset.LOWER_THIRD).background.enabled)
        assertFalse(CaptionStyle.forPreset(CaptionPreset.CLEAN).background.enabled)
    }

    @Test
    fun `ethiopic line height is taller than latin at the same size`() {
        val style = CaptionStyle.Default
        val ethiopic = style.effectiveLineHeight(100f, isEthiopic = true)
        val latin = style.effectiveLineHeight(100f, isEthiopic = false)
        assertEquals(160f, ethiopic, 0.01f)
        assertEquals(128f, latin, 0.01f)
        assertTrue(ethiopic > latin)
    }

    @Test
    fun `the line height multiplier scales both scripts`() {
        val base = CaptionStyle.Default
        val airy = base.copy(lineHeightMultiplier = 1.25f)
        assertEquals(base.effectiveLineHeight(100f, true) * 1.25f, airy.effectiveLineHeight(100f, true), 0.01f)
    }

    @Test
    fun `frame safe insets shrink the usable area`() {
        val frame = FrameSpec.REELS
        assertEquals(0.14f, frame.safeTop, 0.001f)
        assertEquals(1080 * (1 - 0.12), frame.usableWidthPx, 0.01f)
        assertEquals(1920 * (1 - 0.34), frame.usableHeightPx, 0.01f)
    }

    @Test
    fun `a frame without dimensions is rejected`() {
        val error = runCatching { FrameSpec(0, 0) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `presets cover the eight shipped looks`() {
        assertEquals(8, CaptionPreset.entries.size)
        assertEquals(
            listOf("clean", "bold_pop", "karaoke", "boxed", "typewriter", "lower_third", "bounce", "minimal"),
            CaptionPreset.entries.map { it.id },
        )
    }

    @Test
    fun `typewriter progress finishes before the caption ends`() {
        assertEquals(0f, typewriterProgress(0, 1_000), 0.001f)
        assertEquals(1f, typewriterProgress(1_000, 1_000), 0.001f)
        assertEquals(1f, typewriterProgress(900, 1_000), 0.001f)
        assertTrue(typewriterProgress(300, 1_000) < 0.5f)
        assertEquals(1f, typewriterProgress(500, 0), 0.001f)
    }
}
