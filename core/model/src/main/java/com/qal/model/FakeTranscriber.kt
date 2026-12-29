package com.qal.model

import kotlin.math.abs

/**
 * A stand-in for the transcription provider, used until phase 5 wires a real one.
 *
 * It is deliberately *not* random: the same text always produces the same
 * captions and the same word timestamps, so the timeline, the snapping grid and
 * the tests are stable. Word timings are distributed proportionally to word
 * length, which is close enough to real speech to exercise every editor path.
 *
 * The provider boundary is already here: phase 5 replaces this class with a
 * `TranscriptionProvider` implementation and nothing in the editor changes.
 */
class FakeTranscriber(
    private val wordsPerSecond: Float = 2.8f,
    private val maxCharsPerCaption: Int = 40,
) {
    fun transcribe(
        text: String,
        projectId: String,
        startMs: Long = 0L,
        durationMs: Long,
        language: LanguageTag,
    ): List<Caption> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty() || durationMs <= 0) return emptyList()

        val chunks = chunk(words)
        val totalChars = chunks.sumOf { chunk -> chunk.sumOf { it.length + 1 } }.coerceAtLeast(1)

        var cursor = startMs
        return chunks.mapIndexed { chunkIndex, chunk ->
            val share = chunk.sumOf { it.length + 1 }.toFloat() / totalChars
            val span = (durationMs * share).toLong()
                .coerceAtLeast(MIN_CAPTION_DURATION_MS)
            val captionStart = cursor.coerceAtMost((startMs + durationMs - MIN_CAPTION_DURATION_MS).coerceAtLeast(startMs))
            val captionEnd = (captionStart + span).coerceAtMost(startMs + durationMs)
            val captionId = "$projectId-c${chunkIndex + 1}"

            val captionText = chunk.joinToString(" ")
            val innerChars = chunk.sumOf { it.length + 1 }.coerceAtLeast(1)
            var wordCursor = captionStart
            val wordList = chunk.mapIndexed { wordIndex, word ->
                val wordSpan = ((captionEnd - captionStart) * (word.length + 1) / innerChars.toFloat())
                    .toLong()
                    .coerceAtLeast(1L)
                val wordStart = wordCursor
                val wordEnd = if (wordIndex == chunk.lastIndex) captionEnd else (wordCursor + wordSpan).coerceAtMost(captionEnd)
                wordCursor = wordEnd
                Word(
                    id = "$captionId-w${wordIndex + 1}",
                    captionId = captionId,
                    text = word,
                    startMs = wordStart,
                    endMs = wordEnd,
                    confidence = confidenceFor(word, wordIndex),
                    index = wordIndex,
                )
            }

            cursor = captionEnd

            Caption(
                id = captionId,
                projectId = projectId,
                index = chunkIndex,
                text = captionText,
                startMs = captionStart,
                endMs = captionEnd,
                confidence = confidenceFor(captionText, chunkIndex),
                words = wordList,
                flags = emptySet(),
            )
        }
    }

    /** Groups words into caption-sized chunks without splitting a sentence. */
    private fun chunk(words: List<String>): List<List<String>> {
        val result = ArrayList<List<String>>()
        var current = ArrayList<String>()
        var currentLength = 0
        for (word in words) {
            val added = if (current.isEmpty()) word.length else word.length + 1
            val endsSentence = word.endsWith(".") || word.endsWith("?") || word.endsWith("!") ||
                word.endsWith("።") || word.endsWith("፣")
            if (current.isNotEmpty() && currentLength + added > maxCharsPerCaption) {
                result += current
                current = ArrayList()
                currentLength = 0
            }
            current += word
            currentLength += added
            if (endsSentence && currentLength >= maxCharsPerCaption / 2) {
                result += current
                current = ArrayList()
                currentLength = 0
            }
        }
        if (current.isNotEmpty()) result += current
        return result
    }

    /** Deterministic 0.72..0.97 confidence so low-confidence badges are reproducible. */
    private fun confidenceFor(text: String, seed: Int): Float {
        val hash = abs(text.hashCode() * 31 + seed * 17) % 26
        return 0.72f + hash / 100f
    }
}
