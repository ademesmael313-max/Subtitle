package com.qal.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme
import com.qal.model.Caption
import com.qal.model.CaptionFlag

/**
 * The caption timeline.
 *
 * The active caption lifts to 1.03 and the list springs to keep it centred. Rows
 * are mirrored in left-handed mode, which moves the drag handles to the side a
 * left thumb actually reaches.
 */
@Composable
fun CaptionTimeline(
    captions: List<Caption>,
    activeId: String?,
    leftHanded: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val activeIndex = captions.indexOfFirst { it.id == activeId }

    LaunchedEffect(activeId) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem(index = activeIndex)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = QalTheme.spacing.lg, vertical = QalTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(QalTheme.spacing.sm),
    ) {
        items(captions, key = { it.id }) { caption ->
            CaptionRow(
                caption = caption,
                active = caption.id == activeId,
                leftHanded = leftHanded,
                onClick = { onSelect(caption.id) },
            )
        }
    }
}

@Composable
private fun CaptionRow(
    caption: Caption,
    active: Boolean,
    leftHanded: Boolean,
    onClick: () -> Unit,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes
    val motion = QalTheme.motion

    val scale by animateFloatAsState(
        targetValue = if (active) 1.03f else 1f,
        animationSpec = motion.snappy(),
        label = "caption-lift",
    )

    val handle: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(if (active) colors.accent else colors.outline),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(shapes.chip)
            .background(if (active) colors.surfaceVariant else colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        if (leftHanded) {
            handle()
            CaptionText(caption, type.titleMedium, colors.onSurface)
            Spacer(Modifier.weight(1f))
            Timecode(caption, type.caption, colors.onSurfaceVariant)
        } else {
            Timecode(caption, type.caption, colors.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            CaptionText(caption, type.titleMedium, colors.onSurface)
            handle()
        }
    }

    if (caption.flags.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            caption.flags.forEach { flag ->
                FlagChip(flag)
            }
        }
    }
}

@Composable
private fun CaptionText(caption: Caption, style: androidx.compose.ui.text.TextStyle, color: Color) {
    Text(
        text = caption.text,
        style = style,
        color = color,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false),
    )
}

@Composable
private fun Timecode(caption: Caption, style: androidx.compose.ui.text.TextStyle, color: Color) {
    Text(text = caption.timecodeLabel, style = style, color = color)
}

@Composable
private fun FlagChip(flag: CaptionFlag) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val shapes = QalTheme.shapes
    val label = when (flag) {
        CaptionFlag.LOW_CONFIDENCE -> "Low confidence"
        CaptionFlag.STALE_TRANSLATION -> "Translation stale"
        CaptionFlag.MANUAL_EDIT -> "Edited by hand"
        CaptionFlag.OVERLAP -> "Overlaps"
        CaptionFlag.TOO_FAST -> "Too fast"
        CaptionFlag.TOO_LONG -> "Too long"
    }
    Box(
        modifier = Modifier
            .clip(shapes.chip)
            .background(colors.surfaceVariant)
            .padding(horizontal = QalTheme.spacing.sm, vertical = QalTheme.spacing.xs),
    ) {
        Text(label, style = type.caption, color = colors.onSurfaceVariant)
    }
}
