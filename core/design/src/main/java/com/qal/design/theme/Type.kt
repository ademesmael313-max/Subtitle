package com.qal.design.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp

/**
 * Type scale.
 *
 * The product ships Noto Sans and Noto Sans Ethiopic as bundled fonts. The font
 * binaries are not committed to this repository (they are large OFL assets), so
 * the families are wired to the platform default until the files are dropped
 * into `core/design/src/main/res/font/` — see the README in that folder. The
 * switch is one line in [QalFontFamily].
 */
object QalFontFamily {
    val Latin: FontFamily = FontFamily.Default
    val Ethiopic: FontFamily = FontFamily.Default

    /** TODO(phase 2): once res/font/noto_sans_*.ttf and noto_sans_ethiopic_*.ttf exist:
     *  val Latin = FontFamily(Font(R.font.noto_sans_regular), Font(R.font.noto_sans_medium, FontWeight.Medium), ...)
     *  val Ethiopic = FontFamily(Font(R.font.noto_sans_ethiopic_regular), ...)
     */
}

/**
 * Ge'ez glyphs need more vertical room than Latin at the same size: descenders
 * and the Ethiopic wordspace collide with tight line heights. Every Ethiopic
 * style therefore gets a larger line height and a looser trim.
 */
private val EthiopicLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

@Immutable
data class QalType(
    val displaySmall: TextStyle,
    val headlineMedium: TextStyle,
    val titleLarge: TextStyle,
    val titleMedium: TextStyle,
    val bodyLarge: TextStyle,
    val bodyMedium: TextStyle,
    val bodySmall: TextStyle,
    val labelLarge: TextStyle,
    val labelSmall: TextStyle,
    val caption: TextStyle,
    val captionLarge: TextStyle,
    val ethiopicBody: TextStyle,
    val ethiopicTitle: TextStyle,
    val ethiopicCaption: TextStyle,
)

val QalTypeScale = QalType(
    displaySmall = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    caption = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
    // Burned-in caption text: large enough to read on a phone, tight enough to
    // fit two lines inside the Reels safe area.
    captionLarge = TextStyle(
        fontFamily = QalFontFamily.Latin,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    ethiopicBody = TextStyle(
        fontFamily = QalFontFamily.Ethiopic,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 28.sp,
        lineHeightStyle = EthiopicLineHeightStyle,
    ),
    ethiopicTitle = TextStyle(
        fontFamily = QalFontFamily.Ethiopic,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 32.sp,
        lineHeightStyle = EthiopicLineHeightStyle,
    ),
    // 1.6 line height for Ge'ez caption text: the wordspace and the descenders of
    // ሰ/ረ/ተ need the extra room, and the renderer reuses this exact style.
    ethiopicCaption = TextStyle(
        fontFamily = QalFontFamily.Ethiopic,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 32.sp,
        lineHeightStyle = EthiopicLineHeightStyle,
    ),
)

fun QalType.toMaterialTypography(): Typography = Typography(
    displaySmall = displaySmall,
    headlineMedium = headlineMedium,
    titleLarge = titleLarge,
    titleMedium = titleMedium,
    bodyLarge = bodyLarge,
    bodyMedium = bodyMedium,
    bodySmall = bodySmall,
    labelLarge = labelLarge,
    labelSmall = labelSmall,
    labelMedium = labelSmall,
)
