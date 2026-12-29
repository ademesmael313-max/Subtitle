package com.qal.render

import com.qal.model.Caption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleExportTest {

    private val captions = listOf(
        Caption("c2", "ቀድሞ የሚከበሩት ከላይ 50 ብር ያልበሉ", 2_400, 5_200, 0.9f),
        Caption("c1", "ሰላም፣ ዛሬ ገበያውን እንጎለናለን", 0, 2_400, 0.9f),
    )

    @Test
    fun `srt numbers entries from one and sorts by time`() {
        val srt = SubtitleExport.toSrt(captions)
        assertTrue(srt.startsWith("1\n00:00:00,000 --> 00:00:02,400"))
        assertTrue(srt.contains("2\n00:00:02,400 --> 00:00:05,200"))
    }

    @Test
    fun `vtt has the header and dot separators`() {
        val vtt = SubtitleExport.toVtt(captions)
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:00:00.000 --> 00:00:02.400"))
        assertFalse(vtt.contains(",000 -->"))
    }

    @Test
    fun `timestamps handle hours and milliseconds`() {
        val caption = Caption("c1", "late", 3_661_234, 3_662_000, 0.9f)
        assertTrue(SubtitleExport.toSrt(listOf(caption)).contains("01:01:01,234 --> 01:01:02,000"))
    }

    @Test
    fun `negative times are clamped`() {
        val caption = Caption("c1", "early", -500, 1_000, 0.9f)
        assertTrue(SubtitleExport.toSrt(listOf(caption)).contains("00:00:00,000 --> 00:00:01,000"))
    }

    @Test
    fun `empty input produces an empty file`() {
        assertEquals("", SubtitleExport.toSrt(emptyList()))
        assertEquals("WEBVTT\n\n", SubtitleExport.toVtt(emptyList()))
    }

    @Test
    fun `ethiopic text survives round trip`() {
        val srt = SubtitleExport.toSrt(captions)
        assertTrue(srt.contains("ሰላም፣ ዛሬ ገበያውን እንጎለናለን"))
        assertTrue(srt.contains("ቀድሞ የሚከበሩት ከላይ 50 ብር ያልበሉ"))
    }

    @Test
    fun `carriage returns are normalised`() {
        val caption = Caption("c1", "line one\r\nline two", 0, 1_000, 0.9f)
        val srt = SubtitleExport.toSrt(listOf(caption))
        assertTrue(srt.contains("line one\nline two"))
        assertFalse(srt.contains("\r"))
    }
}
