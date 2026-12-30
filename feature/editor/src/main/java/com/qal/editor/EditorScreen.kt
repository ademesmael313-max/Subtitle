@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)

package com.qal.editor

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.calculateBottomPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme
import com.qal.media.PlayerController
import com.qal.model.EditorTool

/**
 * Full-screen editor: preview on top, zoomable waveform timeline in the middle,
 * caption list below, tool dock at the bottom, and a two-detent sheet that never
 * covers the preview.
 *
 * Playback lives in the ViewModel's [PlayerController], so opening a sheet,
 * dragging a handle or animating a split can never restart the video.
 */
@Composable
fun EditorScreen(
    state: EditorUiState,
    player: PlayerController?,
    onEvent: (EditorEvent) -> Unit,
    onBack: () -> Unit,
    onExport: () -> Unit = {},
    onTranscribe: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val spacing = QalTheme.spacing

    BoxWithConstraints(modifier = modifier.fillMaxSize().background(colors.background)) {
        val progress = state.sheetProgressFraction
        val sheetFraction = QalTheme.sizes.sheetHalf +
            (QalTheme.sizes.sheetFull - QalTheme.sizes.sheetHalf) * progress
        val sheetHeight = if (state.openTool != null) maxHeight * sheetFraction else 0.dp

        Column(modifier = Modifier.fillMaxSize().padding(bottom = sheetHeight)) {
            EditorTopBar(
                state = state,
                onBack = onBack,
                onEvent = onEvent,
            )

            if (player != null) {
                PreviewSurface(
                    player = player,
                    state = state,
                    onEvent = onEvent,
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md),
                )
            } else {
                VideoPlaceholder(state = state, modifier = Modifier.weight(1.15f).fillMaxWidth().padding(horizontal = spacing.md))
            }

            WaveformTimeline(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
            )

            CaptionTimeline(
                captions = state.captions,
                activeId = state.activeCaptionId,
                leftHanded = state.leftHanded,
                onSelect = { id -> onEvent(EditorEvent.SelectCaption(id)) },
                modifier = Modifier.weight(1f),
            )

            ToolDock(
                openTool = state.openTool,
                onToolSelected = { tool ->
                    onEvent(EditorEvent.OpenTool(if (state.openTool == tool) null else tool))
                },
                modifier = Modifier.padding(
                    bottom = WindowInsets.safeDrawing
                        .only(WindowInsetsSides.Bottom)
                        .asPaddingValues()
                        .calculateBottomPadding(),
                ),
            )
        }

        state.openTool?.let { tool ->
            DetentedSheet(
                progress = progress,
                height = sheetHeight,
                onDrag = { fraction -> onEvent(EditorEvent.DragSheet(fraction)) },
                onDragEnd = { onEvent(EditorEvent.SettleSheet) },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ToolSheetContent(
                    tool = tool,
                    state = state,
                    onEvent = onEvent,
                    onExport = onExport,
                    onTranscribe = onTranscribe,
                )
            }
        }
    }
}

@Composable
private fun EditorTopBar(
    state: EditorUiState,
    onBack: () -> Unit,
    onEvent: (EditorEvent) -> Unit,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Back to projects", tint = colors.onSurface)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.project.title,
                style = type.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${state.project.language.nativeName} · ${state.project.durationLabel}",
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AutosaveIndicator(state = state)
        TopBarAction(label = "Undo", description = "Undo", enabled = state.canUndo) { onEvent(EditorEvent.Undo) }
        TopBarAction(label = "Redo", description = "Redo", enabled = state.canRedo) { onEvent(EditorEvent.Redo) }
        TopBarAction(
            label = "Guide",
            description = if (state.safeZoneVisible) "Hide safe-zone guide" else "Show safe-zone guide",
            active = state.safeZoneVisible,
        ) { onEvent(EditorEvent.ToggleSafeZone) }
        TopBarAction(
            label = "Left",
            description = if (state.leftHanded) "Left-handed timeline on" else "Left-handed timeline off",
            active = state.leftHanded,
        ) { onEvent(EditorEvent.ToggleLeftHanded) }
    }
}

@Composable
private fun AutosaveIndicator(state: EditorUiState) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val label = when (state.autosave) {
        AutosaveState.Idle -> ""
        AutosaveState.Saving -> "Saving…"
        AutosaveState.Saved -> "Saved"
        AutosaveState.Error -> "Not saved"
    }
    if (label.isEmpty()) return
    Text(
        text = label,
        style = type.labelSmall,
        color = if (state.autosave == AutosaveState.Error) colors.warning else colors.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

@Composable
private fun VideoPlaceholder(state: EditorUiState, modifier: Modifier = Modifier) {
    val shapes = QalTheme.shapes
    val type = QalTheme.type
    val spacing = QalTheme.spacing

    Box(
        modifier = modifier
            .clip(shapes.card)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.hsv(state.project.accentHue, 0.5f, 0.42f),
                        Color.hsv(state.project.accentHue, 0.65f, 0.16f),
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(shapes.pill)
                    .background(QalTheme.colors.scrim),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White)
            }
            Text(
                text = "Preview unavailable",
                style = type.labelLarge,
                color = Color.White,
                modifier = Modifier.padding(top = spacing.sm),
            )
        }
    }
}

/** Compact 48 dp action for the editor's top bar. */
@Composable
private fun TopBarAction(
    label: String,
    description: String,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    Box(
        modifier = Modifier
            .height(48.dp)
            .clip(QalTheme.shapes.chip)
            .background(if (active) colors.accent else Color.Transparent)
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = type.labelSmall,
            color = when {
                !enabled -> colors.outline
                active -> colors.onAccent
                else -> colors.onSurfaceVariant
            },
        )
    }
}
