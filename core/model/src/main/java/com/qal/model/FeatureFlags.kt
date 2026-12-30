package com.qal.model

/**
 * Feature flags.
 *
 * Every phase-7 feature ships behind one of these, and **every flag defaults to
 * off**. A flag that defaults on is not a flag, it is a release.
 *
 * The point is not remote configuration — there is no flag service yet. The point
 * is that a feature which cannot be verified on a device must not be reachable by
 * a user. Flipping a flag is a deliberate, reviewable act, and the default state of
 * an unverified feature is "off".
 *
 * [unverified] is the honest marker: a feature can be implemented and still be
 * unverified, and the UI should say so rather than pretend.
 */
enum class FeatureFlag(
    /** Whether the feature is reachable at all. */
    val defaultEnabled: Boolean,
    /** Whether it has been verified on a real device. */
    val verified: Boolean,
    /** What is missing before it can be enabled. */
    val blockedBy: String,
) {
    /** Fix once, fix all, with a personal glossary. */
    GLOSSARY_APPLY_ALL(
        defaultEnabled = false,
        verified = false,
        blockedBy = "no apply-to-all UI; backend glossary is per-job only",
    ),

    /** Confidence heatmap with "Next doubt", hidden when the provider gives none. */
    CONFIDENCE_HEATMAP(
        defaultEnabled = false,
        verified = false,
        blockedBy = "no provider returns confidence yet (dryrun only)",
    ),

    /** Mixed-language handling with an optional transliteration toggle. */
    TRANSLITERATION(
        defaultEnabled = false,
        verified = false,
        blockedBy = "curated syllable table only; coverage not validated by a native speaker",
    ),

    /** Bilingual stacked captions, styled separately. */
    BILINGUAL_CAPTIONS(
        defaultEnabled = false,
        verified = false,
        blockedBy = "not implemented",
    ),

    /** On-device face-aware placement with manual override. */
    FACE_AWARE_PLACEMENT(
        defaultEnabled = false,
        verified = false,
        blockedBy = "not implemented",
    ),

    /** Full brand kit: fonts, colours, logo and position in one tap. */
    FULL_BRAND_KIT(
        defaultEnabled = false,
        verified = false,
        blockedBy = "brand_presets stores a style only; no logo or position",
    ),

    /** Batch export of one clip in several languages, with cost and time shown first. */
    BATCH_EXPORT(
        defaultEnabled = false,
        verified = false,
        blockedBy = "not implemented",
    ),
    ;

    companion object {
        /**
         * The flags that are safe to show in a build.
         *
         * Today that is none of them: every phase-7 feature is either unverified or
         * unimplemented. The function exists so that the answer is computed rather
         * than hardcoded at each call site.
         */
        fun enabled(overrides: Map<FeatureFlag, Boolean> = emptyMap()): Set<FeatureFlag> =
            entries.filter { flag -> overrides[flag] ?: flag.defaultEnabled }.toSet()

        fun isEnabled(flag: FeatureFlag, overrides: Map<FeatureFlag, Boolean> = emptyMap()): Boolean =
            flag in enabled(overrides)
    }
}
