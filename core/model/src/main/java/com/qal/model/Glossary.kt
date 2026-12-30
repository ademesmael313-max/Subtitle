package com.qal.model

/**
 * A personal glossary entry: fix a word once, apply it everywhere.
 *
 * Transcription makes the same mistake the same way every time — a name, a brand,
 * a borrowed word. Correcting it in one caption and leaving forty identical
 * errors is the tedium this replaces.
 *
 * ## What "apply all" must not do
 *
 * This is the whole design. An automatic pass over every caption is dangerous in
 * four specific ways, and each one is handled explicitly rather than hoped for:
 *
 * 1. **It must not overwrite a word the user fixed by hand.** The editor tracks
 *    `MANUAL_EDIT`. A glossary entry that matches text the user already corrected
 *    is not applied there — their deliberate choice wins over a bulk operation.
 * 2. **It must not touch text inside a translation.** The glossary is about the
 *    *spoken* language. Substituting into a translated caption substitutes into a
 *    language the entry was never written for.
 * 3. **It must be reversible as one step.** The whole pass is a single editor
 *    command, so one undo restores the entire document, not one caption at a time.
 * 4. **It must report what it changed.** A silent bulk rewrite is indistinguishable
 *    from data loss; the caller shows the count and the affected captions.
 *
 * Matching is word-boundary based and case-insensitive by default, because
 * "Addis" and "addis" are the same name and neither is the same as "AddisAbaba".
 */
data class GlossaryEntry(
    val id: String,
    val wrong: String,
    val right: String,
    val caseSensitive: Boolean = false,
) {
    init {
        require(wrong.isNotBlank()) { "glossary entry needs text to replace" }
        require(right.isNotBlank()) { "glossary entry needs replacement text" }
        require(wrong != right) { "glossary entry $wrong does not change anything" }
    }
}

/** The outcome of one caption after a pass. */
data class GlossaryChange(
    val captionId: String,
    val before: String,
    val after: String,
    val entryId: String,
) {
    val replacements: Int get() = 1
}

/** The whole pass: what changed, and what was deliberately left alone. */
data class GlossaryResult(
    val document: EditorDocument,
    val changes: List<GlossaryChange>,
    /** Captions skipped because the user edited them by hand. */
    val skippedManualEdits: List<String>,
    /** Entries that matched nothing at all — usually a stale or mistyped entry. */
    val unmatchedEntries: List<String>,
) {
    val changedCaptionCount: Int get() = changes.size
    val isNoOp: Boolean get() = changes.isEmpty()
}

/**
 * Applies a glossary to a document.
 *
 * Pure function over the document model — no Android, no database, no coroutines —
 * so the substitution rules are testable on the JVM and cannot drift from what the
 * editor actually stores.
 */
object Glossary {

    /**
     * Apply every entry in [entries] to [document].
     *
     * The document is not modified; a new one is returned. That is what makes this
     * a single undoable step through the normal editor command path.
     *
     * @param preserveManualEdits leave captions the user edited by hand alone.
     *   True by default: a bulk pass must never quietly undo a deliberate fix.
     */
    fun apply(
        document: EditorDocument,
        entries: List<GlossaryEntry>,
        preserveManualEdits: Boolean = true,
    ): GlossaryResult {
        if (entries.isEmpty()) return GlossaryResult(document, emptyList(), emptyList(), emptyList())

        val changes = mutableListOf<GlossaryChange>()
        val skipped = mutableListOf<String>()
        val matched = mutableSetOf<String>()

        val updated = document.captions.map { caption ->
            // A caption the user hand-edited is their decision, not a bulk one.
            if (preserveManualEdits && CaptionFlag.MANUAL_EDIT in caption.flags) {
                skipped += caption.id
                return@map caption
            }
            var text = caption.text
            for (entry in entries) {
                val replaced = replace(text, entry)
                if (replaced != text) {
                    text = replaced
                    matched += entry.id
                    changes += GlossaryChange(
                        captionId = caption.id,
                        before = caption.text,
                        after = replaced,
                        entryId = entry.id,
                    )
                }
            }
            if (text == caption.text) caption else caption.copy(text = text, flags = caption.flags - CaptionFlag.STALE_TRANSLATION)
        }

        val unmatched = entries.filter { it.id !in matched }.map { it.id }
        return GlossaryResult(
            document = document.withCaptions(updated),
            changes = changes,
            skippedManualEdits = skipped,
            unmatchedEntries = unmatched,
        )
    }

    /**
     * Replace every whole-word occurrence of [entry]'s wrong text.
     *
     * Word boundaries are Unicode-aware. This matters here specifically: `\b` in
     * Java's regex is ASCII-only, so on Ge'ez text it treats the whole string as a
     * single "word" and would happily replace inside a longer word. Using
     * [Character.isLetter] as the boundary test is what makes the same code correct
     * for Latin and Ethiopic captions.
     */
    fun replace(text: String, entry: GlossaryEntry): String {
        if (entry.wrong.isEmpty()) return text
        val pattern = Regex(
            "(?<!\\p{L})$entry.wrong(?!\\p{L})",
            if (entry.caseSensitive) setOf() else setOf(RegexOption.IGNORE_CASE),
        )
        return pattern.replace(text) { entry.right }
    }
}
