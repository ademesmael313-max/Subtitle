package com.qal.design.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Spacing scale. Screens never use raw dp for layout gaps. */
@Immutable
data class QalSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val xxxl: Dp = 48.dp,
    /** Minimum touch target, per the accessibility requirement. */
    val touchTarget: Dp = 48.dp,
)

/** Large, soft surfaces; one pill shape for primary actions. */
@Immutable
data class QalShapes(
    val card: RoundedCornerShape = RoundedCornerShape(28.dp),
    val sheet: RoundedCornerShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    val pill: RoundedCornerShape = RoundedCornerShape(percent = 50),
    val chip: RoundedCornerShape = RoundedCornerShape(12.dp),
    val thumbnail: RoundedCornerShape = RoundedCornerShape(20.dp),
)

/** Sizes that recur across screens (dock height, sheet detents, preview radius). */
@Immutable
data class QalSizes(
    val bottomBarHeight: Dp = 76.dp,
    val createButton: Dp = 64.dp,
    val dockHeight: Dp = 72.dp,
    val sheetHalf: Float = 0.42f,
    val sheetFull: Float = 0.82f,
    val thumbnailAspect: Float = 9f / 16f,
    val previewMaxAspect: Float = 9f / 16f,
)
