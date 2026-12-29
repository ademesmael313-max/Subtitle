package com.qal.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportValidationTest {

    private fun metadata(
        durationMs: Long = 60_000,
        mimeType: String? = "video/mp4",
        hasAudioTrack: Boolean = true,
        sizeBytes: Long = 20L * 1024 * 1024,
    ) = MediaMetadata(uri = "content://media/1", durationMs = durationMs, mimeType = mimeType, hasAudioTrack = hasAudioTrack, sizeBytes = sizeBytes)

    private val plenty = 2L * 1024 * 1024 * 1024

    @Test
    fun `a valid vertical clip passes`() {
        assertNull(validateImport(metadata(), freeBytes = plenty))
    }

    @Test
    fun `a clip over the limit is rejected with its length`() {
        val failure = validateImport(metadata(durationMs = 181_000), freeBytes = plenty)!!
        assertEquals(ImportFailureReason.TOO_LONG, failure.reason)
        assertEquals("181s > 180s", failure.detail)
    }

    @Test
    fun `the duration limit is configurable`() {
        val limits = ImportLimits(maxDurationMs = 30_000)
        assertEquals(ImportFailureReason.TOO_LONG, validateImport(metadata(durationMs = 45_000), limits, plenty)!!.reason)
    }

    @Test
    fun `an unknown container is rejected`() {
        assertEquals(
            ImportFailureReason.UNSUPPORTED_FORMAT,
            validateImport(metadata(mimeType = "video/x-msvideo"), freeBytes = plenty)!!.reason,
        )
        assertEquals(
            ImportFailureReason.UNSUPPORTED_FORMAT,
            validateImport(metadata(mimeType = null), freeBytes = plenty)!!.reason,
        )
    }

    @Test
    fun `a clip without audio is rejected`() {
        assertEquals(
            ImportFailureReason.NO_AUDIO_TRACK,
            validateImport(metadata(hasAudioTrack = false), freeBytes = plenty)!!.reason,
        )
    }

    @Test
    fun `not enough free storage is rejected`() {
        assertEquals(
            ImportFailureReason.NOT_ENOUGH_STORAGE,
            validateImport(metadata(), freeBytes = 50L * 1024 * 1024)!!.reason,
        )
    }

    @Test
    fun `an unreadable or empty file is rejected`() {
        assertEquals(ImportFailureReason.UNREADABLE, validateImport(null, freeBytes = plenty)!!.reason)
        assertEquals(ImportFailureReason.UNREADABLE, validateImport(metadata(durationMs = 0), freeBytes = plenty)!!.reason)
        assertEquals(ImportFailureReason.EMPTY, validateImport(metadata(sizeBytes = 0), freeBytes = plenty)!!.reason)
    }

    @Test
    fun `policy failures are reported before device state`() {
        val failure = validateImport(metadata(durationMs = 200_000), freeBytes = 0)!!
        assertEquals(ImportFailureReason.TOO_LONG, failure.reason)
    }

    @Test
    fun `rotation swaps the display dimensions`() {
        val rotated = metadata().copy(width = 1_920, height = 1_080, rotationDegrees = 90)
        assertEquals(1_080, rotated.displayWidth)
        assertEquals(1_920, rotated.displayHeight)
        assertTrue(rotated.isVertical)
        assertEquals(0.5625f, rotated.aspectRatio, 0.001f)
    }
}
