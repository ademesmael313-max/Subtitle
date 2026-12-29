package com.qal.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme
import com.qal.model.Caption
import com.qal.model.CaptionWarning
import com.qal.model.SnapEngine
import com.qal.model.wordBoundaries

/**
 * The timeline: waveform, caption blocks, handles and the playhead.
 *
 * Two rules drive the layout. First, horizontal space is time: one pixel is
 * `1 / pixelsPerSecond` seconds, so pinch zoom is the only thing that changes how
 * much of the clip is visible, and the waveform is resampled rather than
 * stretched. Second, every drag has a button twin, because a handle is not a
 * target a TalkBack user can operate.
 */
@Composable
fun WaveformTimeline(
    state: EditorUiState,
    onEvent: (EditorEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes
    val motion = QalTheme.motion
    val density = LocalDensity.current
    val view = LocalView.current

    val scrollState = rememberScrollState()
    val haptics = rememberSnapHaptics(enabled = true)
    val snap = remember(state.captions) { SnapEngine(state.captions.wordBoundaries(), thresholdMs = SNAP_THRESHOLD_MS) }

    val pixelsPerSecond = state.pixelsPerSecond
    val durationMs = state.project.durationMs.coerceAtLeast(1)
    val contentWidth = with(density) { ((durationMs / 1000f) * pixelsPerSecond).dp }

    // Keep the active card centred without ever moving playback: this is a scroll
    // of the viewport, not a change to the document or the player.
    LaunchedEffect(state.activeCaptionId, pixelsPerSecond) {
        val active = state.activeCaption ?: return@LaunchedEffect
        val centrePx = with(density) { (((active.startMs + active.endMs) / 2f) / 1000f * pixelsPerSecond).toDp().toPx() }
        val viewportPx = scrollState.viewportSize.toFloat()
        if (viewportPx > 0f) {
            val target = (centrePx - viewportPx / 2f).toInt().coerceAtLeast(0)
            scrollState.animateScrollTo(target)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(TIMELINE_HEIGHT)
                .clip(shapes.card)
                .background(colors.surface)
                .horizontalScroll(scrollState)
                .pointerInput(pixelsPerSecond) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f && zoom.isFinite()) {
                            onEvent(EditorEvent.SetZoom(pixelsPerSecond * zoom))
                        }
                    }
                }
                .pointerInput(pixelsPerSecond, durationMs) {
                    detectTapGestures { offset ->
                        val scrolledMs = scrollState.value / pixelsPerSecond * 1000f
                        val tappedMs = (offset.x / pixelsPerSecond * 1000f + scrolledMs).toLong()
                        onEvent(EditorEvent.Seek(tappedMs.coerceIn(0, durationMs)))
                    }
                },
        ) {
            Box(modifier = Modifier.width(contentWidth).fillMaxHeight()) {
                WaveformCanvas(state = state, modifier = Modifier.fillMaxSize())

                state.captions.forEach { caption ->
                    CaptionBlock(
                        caption = caption,
                        isActive = caption.id == state.activeCaptionId,
                        warnings = state.warnings.filter { it.captionId == caption.id },
                        pixelsPerSecond = pixelsPerSecond,
                        snap = snap,
                        onDragStart = { deltaMs ->
                            val target = caption.startMs + deltaMs
                            val snapped = snap.snap(target)
                            haptics.onSnap(view, snapped.boundaryMs)
                            onEvent(EditorEvent.MoveStart(caption.id, snapped.ms))
                        },
                        onDragEnd = { deltaMs ->
                            val target = caption.endMs + deltaMs
                            val snapped = snap.snap(target)
                            haptics.onSnap(view, snapped.boundaryMs)
                            onEvent(EditorEvent.MoveEnd(caption.id, snapped.ms))
                        },
                        onDragFinished = { haptics.onDragEnd() },
                        onSelect = { onEvent(EditorEvent.SelectCaption(caption.id)) },
                    )
                }

                Playhead(
                    positionMs = state.playbackPositionMs,
                    pixelsPerSecond = pixelsPerSecond,
                )
            }
        }

        TimelineActions(
            state = state,
            onEvent = onEvent,
            modifier = Modifier.padding(top = spacing.sm),
        )
    }
}

@Composable
private fun WaveformCanvas(state: EditorUiState, modifier: Modifier = Modifier) {
    val colors = QalTheme.colors
    val waveform = state.waveform
    val durationMs = state.project.durationMs.coerceAtLeast(1)

    androidx.compose.foundation.Canvas(modifier = modifier) {
        val widthPx = size.width
        val heightPx = size.height

        // Ruler: a tick every N seconds, chosen so labels never collide.
        val tickMs = niceTickMs(state.pixelsPerSecond)
        var tick = 0L
        while (tick <= durationMs) {
            val x = tick / 1000f * state.pixelsPerSecond
            if (x <= widthPx) {
                drawLine(
                    color = colors.outlineVariant,
                    start = Offset(x, 0f),
                    end = Offset(x, heightPx),
                    strokeWidth = 1f,
                )
            }
            tick += tickMs
        }

        val peaks = waveform?.slice(0, durationMs, (widthPx / BAR_WIDTH_PX).toInt().coerceIn(32, 4_000))
        if (peaks == null) {
            drawLine(
                color = colors.outlineVariant,
                start = Offset(0f, heightPx / 2f),
                end = Offset(widthPx, heightPx / 2f),
                strokeWidth = 2f,
            )
            return@Canvas
        }

        val barWidth = widthPx / peaks.size
        val midY = heightPx / 2f
        peaks.forEachIndexed { index, peak ->
            val barHeight = (peak * (heightPx - RULER_HEIGHT_PX) / 2f).coerceAtLeast(1f)
            val x = index * barWidth
            drawLine(
                color = colors.accent.copy(alpha = 0.55f),
                start = Offset(x, midY - barHeight),
                end = Offset(x, midY + barHeight),
                strokeWidth = barWidth.coerceAtMost(3f),
            )
        }
    }
}

@Composable
private fun CaptionBlock(
    caption: Caption,
    isActive: Boolean,
    warnings: List<CaptionWarning>,
    pixelsPerSecond: Float,
    snap: SnapEngine,
    onDragStart: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    onDragFinished: () -> Unit,
    onSelect: () -> Unit,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val shapes = QalTheme.shapes
    val motion = QalTheme.motion

    var appeared by remember(caption.id) { mutableStateOf(false) }
    // A new block grows from its own centre: for a split that reads as the card
    // tearing in two, for a merge as the two cards flowing together. Reduced
    // motion turns the same value into a plain fade.
    val appear by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = motion.standard(BLOCK_APPEAR_MS),
        label = "block-appear-${caption.id}",
    )
    LaunchedEffect(caption.id) { appeared = true }

    val left = (caption.startMs / 1000f * pixelsPerSecond).dp
    val width = ((caption.endMs - caption.startMs) / 1000f * pixelsPerSecond).dp.coerceAtLeast(MIN_BLOCK_WIDTH)

    Box(
        modifier = Modifier
            .offset(x = left, y = 20.dp)
            .width(width)
            .height(BLOCK_HEIGHT)
            .graphicsLayer {
                alpha = appear
                scaleX = 0.92f + 0.08f * appear
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .clip(shapes.chip)
            .background(if (isActive) colors.accent else colors.surfaceVariant)
            .clickable(onClickLabel = "Select caption", onClick = onSelect)
            .semantics {
                contentDescription = "Caption from ${caption.startMs / 1000} to ${caption.endMs / 1000} seconds: ${caption.text}"
            },
    ) {
        Text(
            text = caption.text,
            style = type.labelSmall,
            color = if (isActive) colors.onAccent else colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )

        if (warnings.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(colors.warning),
            )
        }

        if (isActive) {
            Handle(
                alignment = Alignment.CenterStart,
                description = "Drag the start of this caption",
                onDrag = { delta -> onDragStart(delta / pixelsPerSecond * 1000f) },
                onDragFinished = onDragFinished,
            )
            Handle(
                alignment = Alignment.CenterEnd,
                description = "Drag the end of this caption",
                onDrag = { delta -> onDragEnd(delta / pixelsPerSecond * 1000f) },
                onDragFinished = onDragFinished,
            )
        }
    }
}

/** A 48 dp touch target over a 4 dp visual handle. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.Handle(
    alignment: Alignment,
    description: String,
    onDrag: (Float) -> Unit,
    onDragFinished: () -> Unit,
) {
    val colors = QalTheme.colors
    Box(
        modifier = Modifier
            .align(alignment)
            .width(TOUCH_TARGET)
            .fillMaxHeight()
            .pointerInput(description) {
                detectDragGestures(
                    onDragEnd = onDragFinished,
                    onDragCancel = onDragFinished,
                ) { change, drag ->
                    change.consume()
                    onDrag(drag.x)
                }
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(32.dp)
                .clip(com.qal.design.theme.QalTheme.shapes.pill)
                .background(colors.onAccent),
        )
    }
}

@Composable
private fun Playhead(positionMs: Long, pixelsPerSecond: Float) {
    val colors = QalTheme.colors
    val x = (positionMs / 1000f * pixelsPerSecond).dp
    Box(
        modifier = Modifier
            .offset(x = x, y = 0.dp)
            .width(2.dp)
            .fillMaxHeight()
            .background(colors.playhead),
    )
}

/**
 * Every drag and pinch, as a button.
 *
 * 48 dp targets, one action each, labelled for TalkBack: nudge the start, nudge
 * the end, zoom, split, merge, delete, insert. Nothing here is a shortcut for a
 * gesture that has no other route.
 */
@Composable
private fun TimelineActions(
    state: EditorUiState,
    onEvent: (EditorEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = state.activeCaption ?: run {
        Text("No caption selected", style = QalTheme.type.bodySmall, color = QalTheme.colors.onSurfaceVariant, modifier = modifier)
        return
    }
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            ActionButton("Zoom out", "Zoom out") { onEvent(EditorEvent.ZoomOut) }
            ActionButton("Zoom in", "Zoom in") { onEvent(EditorEvent.ZoomIn) }
            ActionButton("Start earlier", "Move start 100 ms earlier") {
                onEvent(EditorEvent.MoveStart(active.id, active.startMs - NUDGE_MS))
            }
            ActionButton("Start later", "Move start 100 ms later") {
                onEvent(EditorEvent.MoveStart(active.id, active.startMs + NUDGE_MS))
            }
            ActionButton("End earlier", "Move end 100 ms earlier") {
                onEvent(EditorEvent.MoveEnd(active.id, active.endMs - NUDGE_MS))
            }
            ActionButton("End later", "Move end 100 ms later") {
                onEvent(EditorEvent.MoveEnd(active.id, active.endMs + NUDGE_MS))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = spacing.xs).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            ActionButton("Split", "Split caption at the playhead") {
                val wordIndex = active.words.indexOfFirst { it.startMs > state.playbackPositionMs }
                    .takeIf { it > 0 }
                onEvent(EditorEvent.Split(active.id, wordIndex))
            }
            ActionButton("Merge", "Merge with the next caption") { onEvent(EditorEvent.Merge(active.id)) }
            ActionButton("Delete", "Delete caption") { onEvent(EditorEvent.Delete(active.id)) }
            ActionButton("Insert", "Insert a caption at the playhead") {
                onEvent(EditorEvent.Insert(state.playbackPositionMs))
            }
            ActionButton("Undo", "Undo") { onEvent(EditorEvent.Undo) }
            ActionButton("Redo", "Redo") { onEvent(EditorEvent.Redo) }
        }

        if (state.warnings.isNotEmpty()) {
            Text(
                text = state.warnings.joinToString(" · ") { it.message },
                style = type.labelSmall,
                color = colors.warning,
                modifier = Modifier.padding(top = spacing.xs),
            )
        }
    }
}

@Composable
private fun ActionButton(label: String, description: String, onClick: () -> Unit) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    Box(
        modifier = Modifier
            .height(TOUCH_TARGET)
            .clip(QalTheme.shapes.chip)
            .background(colors.surfaceVariant)
            .clickable(onClickLabel = description, onClick = onClick)
            .padding(horizontal = QalTheme.spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = type.labelLarge, color = colors.onSurface)
    }
}

/** A tick interval that keeps labels at least 48 dp apart at the current zoom. */
private fun niceTickMs(pixelsPerSecond: Float): Long {
    val minimum = (48f / pixelsPerSecond * 1000f).toLong().coerceAtLeast(100L)
    val candidates = longArrayOf(100, 250, 500, 1_000, 2_000, 5_000, 10_000, 15_000, 30_000, 60_000)
    return candidates.firstOrNull { it >= minimum } ?: 60_000L
}

private const val TIMELINE_HEIGHT = 168
private const val BLOCK_HEIGHT = 96
private const val TOUCH_TARGET = 48
private const val MIN_BLOCK_WIDTH = 28
private const val SNAP_THRESHOLD_MS = 120L
private const val NUDGE_MS = 100L
private const val BAR_WIDTH_PX = 3f
private const val RULER_HEIGHT_PX = 20f
private const val BLOCK_APPEAR_MS = 160
