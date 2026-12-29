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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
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
import com.qal.model.EditorTool
import com.qal.model.Project

/**
 * Full-screen editor shell: video on top, caption timeline in the middle, tool
 * dock at the bottom, and a two-detent sheet that never covers the video.
 *
 * The bottom navigation bar is hidden by the app's nav host while this screen is
 * on top; the editor owns the whole surface.
 */
@Composable
fun EditorScreen(
    state: EditorUiState,
    onBack: () -> Unit,
    onToolSelected: (EditorTool) -> Unit,
    onCloseSheet: () -> Unit,
    onSheetDrag: (Float) -> Unit,
    onSheetSettle: () -> Unit,
    onSelectCaption: (String) -> Unit,
    onToggleLeftHanded: () -> Unit,
    onCaptionTextChange: (String) -> Unit,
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
                project = state.project,
                leftHanded = state.leftHanded,
                onBack = onBack,
                onToggleLeftHanded = onToggleLeftHanded,
            )

            VideoSurface(
                project = state.project,
                isPlaying = state.isPlaying,
                positionMs = state.playbackPositionMs,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                modifier = Modifier
                    .weight(1.15f)
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md),
            )

            CaptionTimeline(
                captions = state.captions,
                activeId = state.activeCaptionId,
                leftHanded = state.leftHanded,
                onSelect = onSelectCaption,
                modifier = Modifier.weight(1f),
            )

            ToolDock(
                openTool = state.openTool,
                onToolSelected = onToolSelected,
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
                onDrag = onSheetDrag,
                onDragEnd = onSheetSettle,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ToolSheetContent(tool = tool, state = state, onCaptionTextChange = onCaptionTextChange)
            }
        }
    }
}

@Composable
private fun EditorTopBar(
    project: Project,
    leftHanded: Boolean,
    onBack: () -> Unit,
    onToggleLeftHanded: () -> Unit,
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
                text = project.title,
                style = type.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${project.language.nativeName} · ${project.durationLabel}",
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onToggleLeftHanded) {
            Icon(
                imageVector = Icons.Default.Menu,
                contentDescription = if (leftHanded) "Left-handed timeline on" else "Left-handed timeline off",
                tint = if (leftHanded) colors.accent else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VideoSurface(
    project: Project,
    isPlaying: Boolean,
    positionMs: Long,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    with(sharedTransitionScope) {
        Box(
            modifier = modifier
                .clip(shapes.card)
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color.hsv(project.accentHue, 0.5f, 0.42f),
                            Color.hsv(project.accentHue, 0.65f, 0.16f),
                        ),
                    ),
                )
                .sharedBounds(
                    rememberSharedContentState(
                        key = "project-${project.id}-bounds",
                        animatedVisibilityScope = animatedVisibilityScope,
                    ),
                    animatedVisibilityScope = animatedVisibilityScope,
                    resizeMode = ResizeMode.scaleToBounds(
                        keepAspectRatio = false,
                        snapping = false,
                    ),
                )
                .clickable { },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(shapes.pill)
                    .background(colors.scrim)
                    .sharedElement(
                        rememberSharedContentState(
                            key = "project-${project.id}-thumb",
                            animatedVisibilityScope = animatedVisibilityScope,
                        ),
                        animatedVisibilityScope = animatedVisibilityScope,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(spacing.md),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Text(
                    text = "${positionMs / 1000.0} s / ${project.durationLabel}",
                    style = type.caption,
                    color = Color.White,
                )
                Text(
                    text = "${project.width}×${project.height}",
                    style = type.caption,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
    }
}
