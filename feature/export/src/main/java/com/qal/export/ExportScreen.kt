@file:OptIn(ExperimentalMaterial3Api::class)

package com.qal.export

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme
import com.qal.model.ExportJob
import com.qal.model.Project
import com.qal.render.CaptionPreset
import com.qal.render.CaptionStyle
import com.qal.render.FrameSpec

/**
 * Export screen: the progress ring wraps the thumbnail, and when the encode
 * finishes the same card becomes the result card.
 *
 * The ring is drawn on a Canvas so it can wrap the card exactly; the card itself
 * never moves, which is what makes the transition read as "the thumbnail finished"
 * rather than "a new screen appeared".
 */
@Composable
fun ExportScreen(
    state: ExportUiState,
    project: Project,
    frame: FrameSpec,
    language: com.qal.model.LanguageTag,
    onStart: (CaptionStyle, FrameSpec, com.qal.model.LanguageTag) -> Unit,
    onToggleSrt: (Boolean) -> Unit,
    onToggleVtt: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onOpen: (String) -> Unit,
    onShare: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes
    val motion = QalTheme.motion

    val animatedProgress by animateFloatAsState(
        targetValue = state.progress,
        animationSpec = motion.standard(240),
        label = "export-progress",
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("Export", style = type.titleLarge, color = colors.onBackground) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = colors.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(220.dp)
                    .aspectRatio(9f / 16f),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shapes.card)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color.hsv(project.accentHue, 0.55f, 0.62f),
                                    Color.hsv(project.accentHue, 0.72f, 0.28f),
                                ),
                            ),
                        ),
                )

                if (state.phase == ExportUiState.Phase.Running) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 8.dp.toPx()
                        val inset = stroke / 2f
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        drawArc(
                            color = colors.surfaceVariant,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke),
                        )
                        drawArc(
                            color = colors.accent,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedProgress,
                            useCenter = false,
                            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke),
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when (state.phase) {
                            ExportUiState.Phase.Idle -> project.title
                            ExportUiState.Phase.Running -> "${(animatedProgress * 100).toInt()}%"
                            ExportUiState.Phase.Done -> "Ready"
                            ExportUiState.Phase.Failed -> "Failed"
                            ExportUiState.Phase.Cancelled -> "Cancelled"
                        },
                        style = type.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "${frame.widthPx}×${frame.heightPx} · ${(project.durationMs / 1000)} s",
                        style = type.caption,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                }
            }

            Spacer(Modifier.height(spacing.xl))

            when (state.phase) {
                ExportUiState.Phase.Idle -> {
                    Text("Captions are burned in. Editing and re-exporting are always free.", style = type.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(spacing.md))
                    ToggleRow("Include SRT", state.includeSrt, onToggleSrt)
                    ToggleRow("Include VTT", state.includeVtt, onToggleVtt)
                    Spacer(Modifier.height(spacing.lg))
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.accent)
                            .clickable {
                                onStart(CaptionStyle.forPreset(CaptionPreset.CLEAN), frame, language)
                            }
                            .padding(horizontal = spacing.xxl, vertical = spacing.md),
                    ) {
                        Text("Export MP4", style = type.labelLarge, color = colors.onAccent)
                    }
                }

                ExportUiState.Phase.Running -> {
                    Text("Rendering on this device. You can keep using Qal.", style = type.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(spacing.md))
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(shapes.pill)
                            .background(colors.surfaceVariant)
                            .clickable(onClick = onCancel)
                            .padding(horizontal = spacing.xl),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Cancel", style = type.labelLarge, color = colors.onSurface)
                    }
                }

                ExportUiState.Phase.Done -> {
                    Text("Saved to Movies/$ALBUM_NAME", style = type.bodyMedium, color = colors.onSurface, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                        state.outputPath?.let { path ->
                            Box(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(shapes.pill)
                                    .background(colors.surfaceVariant)
                                    .clickable { onOpen(path) }
                                    .padding(horizontal = spacing.lg),
                                contentAlignment = Alignment.Center,
                            ) { Text("Open", style = type.labelLarge, color = colors.onSurface) }
                            Box(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(shapes.pill)
                                    .background(colors.accent)
                                    .clickable { onShare(path) }
                                    .padding(horizontal = spacing.lg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Share, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(QalTheme.spacing.xs))
                                    Text("Share", style = type.labelLarge, color = colors.onAccent)
                                }
                            }
                        }
                    }
                }

                ExportUiState.Phase.Failed -> {
                    Text(state.errorMessage ?: "The export failed.", style = type.bodyMedium, color = colors.warning, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(spacing.md))
                    Text("Partial files were deleted. Try again with a shorter clip.", style = type.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }

                ExportUiState.Phase.Cancelled -> {
                    Text("Export cancelled. Nothing was saved.", style = type.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = type.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Kept for the deep-link path: a finished job can be opened straight into its card. */
fun ExportJob.outputOrError(): String? = outputPath ?: error

private const val ALBUM_NAME = GallerySaver.ALBUM_NAME
