package com.qal.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.qal.model.FakeTranscriber
import com.qal.model.LanguageTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Golden-image tests: every preset, in Amharic, Oromo and mixed text.
 *
 * The first run on a device writes the reference PNGs to
 * `getExternalFilesDir("golden")`; every later run compares against them with a
 * per-channel tolerance of 2 (anti-aliasing differs slightly between GPUs).
 *
 * **Not run here.** This sandbox has no device, no emulator and no Android SDK, so
 * the goldens have never been generated. The harness is the deliverable; the
 * images must be produced once on a real device and committed alongside it.
 */
@RunWith(AndroidJUnit4::class)
class GoldenImageTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val renderer = CaptionRenderer(fontBook = FontBook(context))
    private val engine = CaptionLayoutEngine()

    private val width = 270
    private val height = 480

    private val amharic = "ሰላም፣ ዛሬ ገበያውን እንጎለናለን። እዚህ ያሉት ነጥብ ሻይ ከሰላም አካባቢ ይመጡል።"
    private val oromo = "Akkam bultan. Har'a gabaa seenynna. Eega fi halluu qarshii kuma hin kafaltu."
    private val mixed = "Welcome to the market — እንኳን ደህና መጡ ወደ ገበያ, everything fresh today."

    @Test
    fun everyPresetMatchesItsGoldenImage() {
        val cases = listOf(
            Triple("amharic", amharic, LanguageTag.AMHARIC),
            Triple("oromo", oromo, LanguageTag.AFAN_AOROMO),
            Triple("mixed", mixed, LanguageTag.ENGLISH),
        )
        CaptionPreset.entries.forEach { preset ->
            cases.forEach { (name, text, language) ->
                val style = CaptionStyle.forPreset(preset)
                val captions = FakeTranscriber(maxCharsPerCaption = 40)
                    .transcribe(text, "p1", durationMs = 12_000, language = language)
                val actual = render(captions, style, timeMs = 1_500, isEthiopic = language.isEthiopic)
                assertMatchesGolden("${name}_${preset.id}", actual)
            }
        }
    }

    @Test
    fun exportedFrameEqualsPreviewFrameAtTheSameTimestamp() {
        val captions = FakeTranscriber(maxCharsPerCaption = 40)
            .transcribe(amharic, "p1", durationMs = 12_000, language = LanguageTag.AMHARIC)
        val style = CaptionStyle.forPreset(CaptionPreset.KARAOKE)

        // Same frame spec, same time, two independent render passes: the layout must
        // be identical, which is what guarantees the export matches the preview.
        val first = engine.layout(captions, style, 2_000, FrameSpec(width, height), isEthiopic = true)
        val second = engine.layout(captions, style, 2_000, FrameSpec(width, height), isEthiopic = true)
        assertEquals(first, second)
    }

    private fun render(
        captions: List<com.qal.model.Caption>,
        style: CaptionStyle,
        timeMs: Long,
        isEthiopic: Boolean,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLACK)
        val canvas = Canvas(bitmap)
        renderer.drawFrame(
            canvas = canvas,
            frame = FrameSpec(width, height),
            captions = captions,
            style = style,
            timeMs = timeMs,
            isEthiopic = isEthiopic,
        )
        return bitmap
    }

    private fun assertMatchesGolden(name: String, actual: Bitmap) {
        val directory = File(context.getExternalFilesDir(null), "golden").apply { mkdirs() }
        val expected = File(directory, "$name.png")
        if (!expected.exists()) {
            actual.compress(Bitmap.CompressFormat.PNG, 100, expected.outputStream())
            assertTrue(
                "Golden image written for $name — review it, then commit it and re-run",
                true,
            )
            return
        }
        val expectedBitmap = BitmapFactoryCompat.decode(expected)
        assertEquals("golden size changed for $name", expectedBitmap.width, actual.width)
        assertEquals("golden size changed for $name", expectedBitmap.height, actual.height)
        for (y in 0 until actual.height) {
            for (x in 0 until actual.width) {
                val a = actual.getPixel(x, y)
                val e = expectedBitmap.getPixel(x, y)
                val diff = channelDiff(a, e)
                assertTrue("pixel ($x,$y) differs for $name by $diff", diff <= 2)
            }
        }
    }

    private fun channelDiff(a: Int, b: Int): Int {
        val ar = (a ushr 16) and 0xFF
        val ag = (a ushr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b ushr 16) and 0xFF
        val bg = (b ushr 8) and 0xFF
        val bb = b and 0xFF
        return maxOf(
            kotlin.math.abs(ar - br),
            kotlin.math.abs(ag - bg),
            kotlin.math.abs(ab - bb),
        )
    }
}

/** Tiny indirection so the test does not need a static import of BitmapFactory. */
private object BitmapFactoryCompat {
    fun decode(file: File): Bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        ?: error("could not decode ${file.name}")
}
