@file:OptIn(ExperimentalMaterial3Api::class)

package com.qal.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.qal.design.theme.QalTheme
import com.qal.media.PlayerController
import com.qal.model.LanguageTag

/**
 * The preview: video, live caption overlay, safe-zone guide and transport.
 *
 * The overlay is drawn in Compose rather than burned into the video, so it can
 * never drift from the playhead and never costs a re-render of the surface. The
 * same text and style tokens will drive the export renderer in phase 4, which is
 * what keeps preview and export identical.
 */
@Composable
fun PreviewSurface(
    player: PlayerController,
    state: EditorUiState,
    onEvent: (EditorEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    val aspectRatio = if (state.project.height > 0) {
        state.project.width.toFloat() / state.project.height.toFloat()
    } else {
        9f / 16f
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio.coerceIn(0.4f, 1.2f))
                .clip(shapes.card)
                .background(Color.Black),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                update = { view -> view.player = player.exoPlayer },
            )

            CaptionRendererOverlay(state = state)

            if (state.safeZoneVisible) {
                SafeZoneGuide(preset = SafeZonePreset.REELS, modifier = Modifier.fillMaxSize())
            }

            if (state.tapRetimeMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(state.playbackPositionMs) {
                            detectTapGestures { onEvent(EditorEvent.TapRetime(state.playbackPositionMs)) }
                        },
                )
                Text(
                    text = "Tap to set the start of the active caption",
                    style = type.labelSmall,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .background(colors.scrim)
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                )
            }
        }

        Transport(
            state = state,
            onEvent = onEvent,
            modifier = Modifier.padding(top = spacing.sm),
        )
    }
}

/**
 * The caption overlay.
 *
 * This is the *same* renderer the export uses, handed the preview's canvas and the
 * preview's frame size. There is no Compose text layout for captions anywhere in
 * the app: what you see here is what the encoder writes, because both call
 * [CaptionRenderer.drawFrame] with a relative frame spec.
 */
@Composable
private fun CaptionRendererOverlay(state: EditorUiState) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val fontBook = remember { com.qal.render.FontBook(context) }
    val renderer = remember(fontBook) { com.qal.render.CaptionRenderer(fontBook = fontBook) }

    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
        val frame = com.qal.render.FrameSpec(
            widthPx = size.width.toInt().coerceAtLeast(1),
            heightPx = size.height.toInt().coerceAtLeast(1),
        )
        renderer.drawFrame(
            canvas = drawContext.canvas.nativeCanvas,
            frame = frame,
            captions = state.captions,
            style = state.style,
            timeMs = state.playbackPositionMs,
            isEthiopic = state.project.language.isEthiopic,
        )
    }
}

@Composable
private fun Transport(
    state: EditorUiState,
    onEvent: (EditorEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    Column(modifier = modifier.fillMaxWidth()) {
        Slider(
            value = state.playbackPositionMs.toFloat()
                .coerceIn(0f, state.project.durationMs.toFloat().coerceAtLeast(1f)),
            onValueChange = { value ->
                if (!state.isScrubbing) onEvent(EditorEvent.SetScrubbing(true))
                onEvent(EditorEvent.Seek(value.toLong()))
            },
            onValueChangeFinished = { onEvent(EditorEvent.SetScrubbing(false)) },
            valueRange = 0f..state.project.durationMs.toFloat().coerceAtLeast(1f),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton48(label = "-1f", description = "Previous frame") { onEvent(EditorEvent.StepBackFrame) }
            IconButton(onClick = { onEvent(EditorEvent.TogglePlay) }) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    tint = colors.onSurface,
                )
            }
            TextButton48(label = "+1f", description = "Next frame") { onEvent(EditorEvent.StepForwardFrame) }

            Spacer(Modifier.width(spacing.md))

            val looping = state.loopCaptionId != null
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(shapes.pill)
                    .background(if (looping) colors.accent else colors.surfaceVariant)
                    .clickable {
                        onEvent(EditorEvent.ToggleLoop(state.activeCaption?.id))
                    }
                    .padding(horizontal = spacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (looping) "Looping" else "Loop",
                    style = type.labelLarge,
                    color = if (looping) colors.onAccent else colors.onSurfaceVariant,
                )
            }

            Spacer(Modifier.width(spacing.sm))

            Text(
                text = "${state.playbackPositionMs / 1000.0} / ${state.project.durationMs / 1000.0} s",
                style = type.caption,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** A 48 dp text button, used where an icon would be ambiguous or unavailable. */
@Composable
private fun TextButton48(label: String, description: String, onClick: () -> Unit) {
    val colors = QalTheme.colors
    Box(
        modifier = Modifier
            .height(48.dp)
            .clip(QalTheme.shapes.chip)
            .background(colors.surfaceVariant)
            .clickable(onClickLabel = description, onClick = onClick)
            .padding(horizontal = QalTheme.spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = QalTheme.type.labelLarge, color = colors.onSurface)
    }
}
