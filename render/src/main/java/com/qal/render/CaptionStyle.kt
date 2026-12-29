package com.qal.render

/**
 * Everything that decides how a caption looks, as plain data.
 *
 * Two rules make this safe to share between preview and export:
 *
 * 1. **No Android types.** Colours are ARGB `Long`s and sizes are fractions of the
 *    frame, so the same style produces the same pixels at 720×1280 and 1080×1920.
 * 2. **No time.** The style says *what* to draw; the renderer's time argument says
 *    *when*. That is what makes seeking and playing produce identical frames.
 */
enum class CaptionPreset(val id: String, val label: String) {
    CLEAN("clean", "Clean"),
    BOLD_POP("bold_pop", "Bold pop"),
    KARAOKE("karaoke", "Karaoke"),
    BOXED("boxed", "Boxed"),
    TYPEWRITER("typewriter", "Typewriter"),
    LOWER_THIRD("lower_third", "News lower-third"),
    BOUNCE("bounce", "Bounce"),
    MINIMAL("minimal", "Minimal"),
}

/** How a caption enters and moves. Every one is a pure function of time. */
enum class AnimationKind { NONE, POP, KARAOKE, TYPEWRITER, BOUNCE, FADE }

enum class CaptionPlacement { BOTTOM, LOWER_THIRD, CENTER, TOP }

enum class TextAlign2 { START, CENTER, END }

enum class FontChoice { NOTO_SANS, NOTO_SANS_ETHIOPIC, SYSTEM_DEFAULT }

data class BackgroundStyle(
    val enabled: Boolean = false,
    val color: Long = 0xCC000000,
    val cornerFraction: Float = 0.012f,
    val horizontalPaddingFraction: Float = 0.03f,
    val verticalPaddingFraction: Float = 0.012f,
) {
    companion object {
        val None = BackgroundStyle(enabled = false)
    }
}

data class CaptionStyle(
    val preset: CaptionPreset = CaptionPreset.CLEAN,
    val font: FontChoice = FontChoice.NOTO_SANS,
    /** Text height as a fraction of the frame height. */
    val sizeFraction: Float = 0.072f,
    val textColor: Long = 0xFFFFFFFF,
    val highlightColor: Long = 0xFFFFD166,
    val outlineWidthFraction: Float = 0.0f,
    val outlineColor: Long = 0xFF101010,
    val shadowRadiusFraction: Float = 0.0f,
    val shadowOffsetFraction: Float = 0.004f,
    val background: BackgroundStyle = BackgroundStyle.None,
    val placement: CaptionPlacement = CaptionPlacement.BOTTOM,
    val animation: AnimationKind = AnimationKind.NONE,
    val alignment: TextAlign2 = TextAlign2.CENTER,
    val maxLines: Int = 2,
    /** Multiplier on the script's own line height (Ethiopic is already taller). */
    val lineHeightMultiplier: Float = 1.0f,
    val uppercase: Boolean = false,
    val letterSpacingEm: Float = 0f,
    /** Extra bottom inset, in frame-height fractions, for platform UI. */
    val bottomInsetFraction: Float = 0.0f,
) {
    /** Ethiopic text needs more air between lines; the multiplier is applied on top. */
    fun effectiveLineHeight(sizePx: Float, isEthiopic: Boolean): Float {
        val base = if (isEthiopic) sizePx * 1.6f else sizePx * 1.28f
        return base * lineHeightMultiplier
    }

    companion object {
        val Default = CaptionStyle()

        /** The eight shipped presets, as starting points a creator can then edit. */
        fun forPreset(preset: CaptionPreset): CaptionStyle = when (preset) {
            CaptionPreset.CLEAN -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.072f,
                animation = AnimationKind.NONE,
                placement = CaptionPlacement.BOTTOM,
            )

            CaptionPreset.BOLD_POP -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.088f,
                outlineWidthFraction = 0.004f,
                shadowRadiusFraction = 0.006f,
                animation = AnimationKind.POP,
                placement = CaptionPlacement.BOTTOM,
            )

            CaptionPreset.KARAOKE -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.082f,
                outlineWidthFraction = 0.0035f,
                highlightColor = 0xFFFFD166,
                animation = AnimationKind.KARAOKE,
                placement = CaptionPlacement.BOTTOM,
            )

            CaptionPreset.BOXED -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.070f,
                background = BackgroundStyle(
                    enabled = true,
                    color = 0xCC101010,
                    cornerFraction = 0.014f,
                    horizontalPaddingFraction = 0.032f,
                    verticalPaddingFraction = 0.014f,
                ),
                animation = AnimationKind.FADE,
                placement = CaptionPlacement.BOTTOM,
            )

            CaptionPreset.TYPEWRITER -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.070f,
                outlineWidthFraction = 0.0025f,
                animation = AnimationKind.TYPEWRITER,
                placement = CaptionPlacement.BOTTOM,
            )

            CaptionPreset.LOWER_THIRD -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.058f,
                background = BackgroundStyle(
                    enabled = true,
                    color = 0xE6101010,
                    cornerFraction = 0.0f,
                    horizontalPaddingFraction = 0.04f,
                    verticalPaddingFraction = 0.016f,
                ),
                alignment = TextAlign2.START,
                animation = AnimationKind.POP,
                placement = CaptionPlacement.LOWER_THIRD,
            )

            CaptionPreset.BOUNCE -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.080f,
                outlineWidthFraction = 0.003f,
                animation = AnimationKind.BOUNCE,
                placement = CaptionPlacement.CENTER,
            )

            CaptionPreset.MINIMAL -> CaptionStyle(
                preset = preset,
                sizeFraction = 0.052f,
                shadowRadiusFraction = 0.004f,
                animation = AnimationKind.FADE,
                placement = CaptionPlacement.TOP,
            )
        }
    }
}

/**
 * Compact, stable serialisation of a style.
 *
 * Stored as one string so the database never needs to know about rendering, and so
 * adding a field later is a decode default rather than a migration.
 */
fun CaptionStyle.encode(): String = listOf(
    preset.id,
    font.name,
    sizeFraction,
    textColor,
    highlightColor,
    outlineWidthFraction,
    outlineColor,
    shadowRadiusFraction,
    shadowOffsetFraction,
    background.enabled,
    background.color,
    background.cornerFraction,
    background.horizontalPaddingFraction,
    background.verticalPaddingFraction,
    placement.name,
    animation.name,
    alignment.name,
    maxLines,
    lineHeightMultiplier,
    uppercase,
    letterSpacingEm,
    bottomInsetFraction,
).joinToString(separator = "|") { it.toString() }

fun decodeCaptionStyle(raw: String): CaptionStyle {
    val parts = raw.split('|')
    fun at(index: Int, fallback: String = ""): String = parts.getOrNull(index) ?: fallback
    fun float(index: Int, fallback: Float): Float = at(index).toFloatOrNull() ?: fallback
    fun long(index: Int, fallback: Long): Long = at(index).toLongOrNull() ?: fallback
    fun int(index: Int, fallback: Int): Int = at(index).toIntOrNull() ?: fallback
    fun bool(index: Int, fallback: Boolean): Boolean = at(index).toBooleanStrictOrNull() ?: fallback
    return CaptionStyle(
        preset = CaptionPreset.entries.firstOrNull { it.id == at(0) } ?: CaptionPreset.CLEAN,
        font = FontChoice.entries.firstOrNull { it.name == at(1) } ?: FontChoice.NOTO_SANS,
        sizeFraction = float(2, 0.072f),
        textColor = long(3, 0xFFFFFFFF),
        highlightColor = long(4, 0xFFFFD166),
        outlineWidthFraction = float(5, 0f),
        outlineColor = long(6, 0xFF101010),
        shadowRadiusFraction = float(7, 0f),
        shadowOffsetFraction = float(8, 0.004f),
        background = BackgroundStyle(
            enabled = bool(9, false),
            color = long(10, 0xCC000000),
            cornerFraction = float(11, 0.012f),
            horizontalPaddingFraction = float(12, 0.03f),
            verticalPaddingFraction = float(13, 0.012f),
        ),
        placement = CaptionPlacement.entries.firstOrNull { it.name == at(14) } ?: CaptionPlacement.BOTTOM,
        animation = AnimationKind.entries.firstOrNull { it.name == at(15) } ?: AnimationKind.NONE,
        alignment = TextAlign2.entries.firstOrNull { it.name == at(16) } ?: TextAlign2.CENTER,
        maxLines = int(17, 2),
        lineHeightMultiplier = float(18, 1f),
        uppercase = bool(19, false),
        letterSpacingEm = float(20, 0f),
        bottomInsetFraction = float(21, 0f),
    )
}

/** A creator's saved style, shown in the Style sheet as "Brand". */
data class BrandPreset(
    val id: String,
    val name: String,
    val style: CaptionStyle,
    val updatedAtEpochMs: Long,
)
