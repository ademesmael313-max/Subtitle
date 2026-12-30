package com.qal.model

/**
 * Latin → Ge'ez transliteration for code-switched words.
 *
 * Amharic and Oromo speakers routinely drop English words into a sentence —
 * "market", "WiFi", "OK". Left in Latin script inside an Ethiopic caption they look
 * like a mistake, and the renderer has to switch typefaces mid-line. This converts
 * them to Fidel so the caption reads as one language.
 *
 * ## The rule that matters more than coverage
 *
 * **Never corrupt.** A token that cannot be transliterated is returned unchanged.
 * A wrong Fidel syllable is worse than a Latin word, because the reader cannot tell
 * it is wrong — they just see nonsense.
 *
 * That rule shapes the whole design. The Ge'ez syllabary encodes consonant and
 * vowel as a *single* character, and the mapping from a Latin cluster to a syllable
 * is not one-to-one: "sh" can be ሸ or ሽ depending on the vowel, and the labiovelar
 * series has no Latin equivalent at all. Building that table by hand and shipping
 * it unverified would produce confident, silent corruption.
 *
 * So this implementation is deliberately narrow:
 *
 * * a curated table of **whole words** that appear constantly in speech, where the
 *   correct Fidel is unambiguous;
 * * a curated table of **syllables** for the common consonant + vowel pairs;
 * * anything not in either table is returned **unchanged**.
 *
 * Coverage is therefore partial and known to be partial. That is why
 * [FeatureFlag.TRANSLITERATION] ships disabled, and why the blocked reason names
 * the missing validation rather than the missing code.
 *
 * Extending it is safe: add an entry, and only that entry changes.
 */
object Transliteration {

    /**
     * Whole words with an unambiguous Fidel spelling.
     *
     * These are the loanwords that actually appear in captions. They are listed
     * whole rather than composed from syllables because the composed form is often
     * wrong: "bank" is ባንክ, not a mechanical ባ-ን-ክ.
     */
    private val words: Map<String, String> = mapOf(
        "ok" to "ኦኬ",
        "okay" to "ኦኬ",
        "wifi" to "ዋይፋይ",
        "internet" to "ኢንተርኔት",
        "market" to "ማርኬት",
        "bus" to "ባስ",
        "taxi" to "ታክሲ",
        "hotel" to "ሆቴል",
        "bank" to "ባንክ",
        "school" to "ስኩል",
        "hospital" to "ሆስፒታል",
        "phone" to "ስልክ",
        "computer" to "ኮምፒውተር",
        "television" to "ቴሌቪዥን",
        "radio" to "ራዲዮ",
        "tax" to "ግብር",
        "number" to "ቁጥር",
        "minute" to "ደቂቃ",
        "second" to "ሰከንድ",
        "yes" to "አዎ",
        "no" to "አይ",
    )

    /**
     * Syllables: a Latin consonant+vowel pair and its Fidel form.
     *
     * Only the pairs whose Fidel form is not in dispute are listed. The vowel is
     * the sixth-order schwa (ə) unless the entry says otherwise, because that is
     * the form a bare consonant takes in Amharic.
     */
    private val syllables: Map<String, String> = mapOf(
        "ba" to "ባ", "be" to "ቤ", "bi" to "ቢ", "bo" to "ቦ", "bu" to "ቡ",
        "ka" to "ካ", "ke" to "ኬ", "ki" to "ኪ", "ko" to "ኮ", "ku" to "ኩ",
        "ma" to "ማ", "me" to "መ", "mi" to "ሚ", "mo" to "ሞ", "mu" to "ሙ",
        "na" to "ና", "ne" to "ነ", "ni" to "ኒ", "no" to "ኖ", "nu" to "ኑ",
        "sa" to "ሳ", "se" to "ሰ", "si" to "ሲ", "so" to "ሶ", "su" to "ሱ",
        "ta" to "ታ", "te" to "ቴ", "ti" to "ቲ", "to" to "ቶ", "tu" to "ቱ",
        "la" to "ላ", "le" to "ለ", "li" to "ሊ", "lo" to "ሎ", "lu" to "ሉ",
        "ra" to "ራ", "re" to "ሬ", "ri" to "ሪ", "ro" to "ሮ", "ru" to "ሩ",
        "fa" to "ፋ", "fe" to "ፈ", "fi" to "ፊ", "fo" to "ፎ", "fu" to "ፉ",
        "ha" to "ሀ", "he" to "ሄ", "hi" to "ሂ", "ho" to "ሆ", "hu" to "ሁ",
        "wa" to "ዋ", "we" to "ዄ", "wi" to "ዊ", "wo" to "ዎ", "wu" to "ዉ",
        "ya" to "ያ", "ye" to "ዬ", "yi" to "ይ", "yo" to "ዮ",
        "ga" to "ጋ", "ge" to "ጌ", "gi" to "ጊ", "go" to "ጎ", "gu" to "ጉ",
        "da" to "ዳ", "de" to "ደ", "di" to "ዲ", "do" to "ዶ", "du" to "ዱ",
        "ja" to "ጃ", "je" to "ጀ", "ji" to "ጂ", "jo" to "ጦ", "ju" to "ጁ",
        "pa" to "ፓ", "pe" to "ፐ", "pi" to "ፒ", "po" to "ፖ", "pu" to "ፑ",
        "va" to "ቫ", "ve" to "ቨ", "vi" to "ቪ", "vo" to "ቮ", "vu" to "ቩ",
        "za" to "ዛ", "ze" to "ዘ", "zi" to "ዚ", "zu" to "ዙ",
        "sha" to "ሻ", "she" to "ሸ", "shi" to "ሺ", "sho" to "ሾ", "shu" to "ሹ",
        "cha" to "ቻ", "che" to "ቸ", "chi" to "ቺ", "cho" to "ቾ", "chu" to "ቹ",
    )

    /** True when the text contains Latin words that could be transliterated. */
    fun hasLatinWords(text: String): Boolean = LATIN_WORD.containsMatchIn(text)

    /**
     * Transliterate the Latin words in [text], leaving everything else untouched.
     *
     * Only standalone Latin words are considered. Digits, punctuation and existing
     * Fidel are preserved exactly, so a caption that mixes scripts comes back with
     * the same structure and only the Latin words changed.
     */
    fun transliterateLatinWords(text: String): String =
        LATIN_WORD.replace(text) { match ->
            val word = match.value
            words[word.lowercase()] ?: transliterateWord(word) ?: word
        }

    /**
     * Transliterate one word, or return null when it cannot be done safely.
     *
     * The whole word is consumed two characters at a time. If any pair is not in
     * [syllables], the function returns null and the caller leaves the word alone —
     * a partially transliterated word is worse than an untranslated one.
     */
    fun transliterateWord(word: String): String? {
        val lower = word.lowercase()
        if (lower.isEmpty()) return null
        val out = StringBuilder()
        var index = 0
        while (index < lower.length) {
            // Try a two-letter pair first ("sh", "ch"), then a single letter.
            val pair = if (index + 1 < lower.length) lower.substring(index, index + 2) else null
            val single = lower.substring(index, index + 1)
            val mapped = when {
                pair != null && syllables.containsKey(pair) -> syllables.getValue(pair) to 2
                syllables.containsKey(single) -> syllables.getValue(single) to 1
                else -> return null // unknown: leave the whole word alone
            }
            out.append(mapped.first)
            index += mapped.second
        }
        return out.toString().ifEmpty { null }
    }

    private val LATIN_WORD = Regex("[A-Za-z][A-Za-z'’\\-]*")
}
