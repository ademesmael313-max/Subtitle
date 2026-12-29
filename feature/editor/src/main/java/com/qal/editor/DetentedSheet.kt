package com.qal.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme

/**
 * A sheet with exactly two detents: half and full.
 *
 * It is deliberately not a `ModalBottomSheet`. A modal sheet covers the video,
 * and the editor's rule is that the video shrinks but is never covered. The
 * parent reserves the sheet's height, so the preview above it compresses as the
 * sheet grows.
 *
 * Dragging is continuous (the parent receives a 0..1 fraction and can animate
 * it), which is what makes the motion interruptible: a drag mid-animation simply
 * retargets the same `Animatable`.
 */
@Composable
fun DetentedSheet(
    progress: Float,
    height: Dp,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = QalTheme.colors
    val shapes = QalTheme.shapes
    val spacing = QalTheme.spacing

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                ) { change, dragAmount ->
                    change.consume()
                    val delta = if (size.height == 0) 0f else -dragAmount / size.height
                    onDrag((progress + delta).coerceIn(0f, 1f))
                }
            },
        color = colors.surface,
        shape = shapes.sheet,
        tonalElevation = 3.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = spacing.lg)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(4.dp)
                        .clip(shapes.pill)
                        .background(colors.outline),
                )
            }
            Column(modifier = Modifier.fillMaxSize().padding(bottom = spacing.lg)) {
                content()
            }
        }
    }
}
