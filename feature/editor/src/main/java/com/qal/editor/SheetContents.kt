package com.qal.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme
import com.qal.model.CaptionFlag
import com.qal.render.CaptionPreset
import com.qal.render.CaptionStyle
import com.qal.render.decodeCaptionStyle
import com.qal.model.EditorTool

/**
 * The body of each tool sheet.
 *
 * Phase 2 ships the shell: the controls are real (text, timing, presets,
 * translation panes, export formats) but they do not persist yet. Nothing here
 * pretends to have written to a project.
 */
@Composable
fun ToolSheetContent(
    tool: EditorTool,
    state: EditorUiState,
    onEvent: (EditorEvent) -> Unit,
    onExport: () -> Unit = {},
    onTranscribe: () -> Unit = {},
) {
    val colors = QalTheme.colors
    val type = QalTheme.type

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = QalTheme.spacing.xl),
    ) {
        Text(
            text = tool.label,
            style = type.titleMedium,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(QalTheme.spacing.sm))

        when (tool) {
            EditorTool.TEXT -> TextTool(state, onEvent)
            EditorTool.TIMING -> TimingTool(state)
            EditorTool.STYLE -> StyleTool(state, onEvent)
            EditorTool.TRANSLATE -> TranslateTool(state)
            EditorTool.EXPORT -> ExportTool(state, onExport, onTranscribe)
        }
    }
}

@Composable
private fun TextTool(state: EditorUiState, onEvent: (EditorEvent) -> Unit) {
    val caption = state.activeCaption
    if (caption == null) {
        Note("Select a caption in the timeline to edit it.")
        return
    }
    OutlinedTextField(
        value = caption.text,
        onValueChange = { text -> onEvent(EditorEvent.EditText(caption.id, text)) },
        modifier = Modifier.fillMaxWidth(),
        textStyle = QalTheme.type.ethiopicBody.copy(color = QalTheme.colors.onSurface),
        label = { Text("Caption text") },
        minLines = 2,
        maxLines = 4,
    )
    Spacer(Modifier.height(QalTheme.spacing.sm))
    Note("Editing here also marks the translation stale. Inline editing on the timeline arrives in phase 3.")
}

@Composable
private fun TimingTool(state: EditorUiState) {
    val caption = state.activeCaption ?: run {
        Note("Select a caption to retime it.")
        return
    }
    var start by remember(caption.id) { mutableFloatStateOf(0f) }
    var end by remember(caption.id) { mutableFloatStateOf(1f) }

    Text("Start ${caption.startMs / 1000.0} s", style = QalTheme.type.bodySmall, color = QalTheme.colors.onSurfaceVariant)
    Slider(
        value = start,
        onValueChange = { start = it },
        onValueChangeFinished = {
            onEvent(EditorEvent.MoveStart(caption.id, caption.startMs + ((start - 0.5f) * caption.durationMs).toLong()))
        },
        valueRange = 0f..1f,
    )
    Text("End ${caption.endMs / 1000.0} s", style = QalTheme.type.bodySmall, color = QalTheme.colors.onSurfaceVariant)
    Slider(
        value = end,
        onValueChange = { end = it },
        onValueChangeFinished = {
            onEvent(EditorEvent.MoveEnd(caption.id, caption.endMs + ((end - 0.5f) * caption.durationMs).toLong()))
        },
        valueRange = 0f..1f,
    )

    Spacer(Modifier.height(QalTheme.spacing.md))
    Row(horizontalArrangement = Arrangement.spacedBy(QalTheme.spacing.sm)) {
        SmallButton(icon = Icons.Default.PlayArrow, label = "Tap to retime") { onEvent(EditorEvent.ToggleTapRetime) }
        SmallButton(label = "Split") { onEvent(EditorEvent.Split(caption.id, null)) }
        SmallButton(label = "Merge") { onEvent(EditorEvent.Merge(caption.id)) }
    }
    Spacer(Modifier.height(QalTheme.spacing.sm))
    Note("Handles snap to word boundaries with a light haptic tick.")
}

@Composable
private fun StyleTool(state: EditorUiState, onEvent: (EditorEvent) -> Unit) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes
    var name by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text("Presets", style = type.labelLarge, color = colors.onSurfaceVariant)
        CaptionPreset.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                row.forEach { preset ->
                    val selected = state.style.preset == preset
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shapes.chip)
                            .background(if (selected) colors.accent else colors.surfaceVariant)
                            .clickable {
                                onEvent(EditorEvent.SelectStyle(CaptionStyle.forPreset(preset)))
                            }
                            .padding(vertical = spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = preset.label,
                            style = type.labelLarge,
                            color = if (selected) colors.onAccent else colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Text("Brand presets", style = type.labelLarge, color = colors.onSurfaceVariant)
        if (state.brandPresets.isEmpty()) {
            Note("No saved styles yet. Save the current look below.")
        } else {
            state.brandPresets.forEach { record ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.chip)
                        .background(colors.surfaceVariant)
                        .clickable {
                            onEvent(EditorEvent.SelectStyle(decodeCaptionStyle(record.style)))
                        }
                        .padding(spacing.md),
                ) {
                    Text(record.name, style = type.bodyLarge, color = colors.onSurface)
                }
            }
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            textStyle = type.bodyLarge.copy(color = colors.onSurface),
            label = { Text("Save this style as") },
            singleLine = true,
        )
        Box(
            modifier = Modifier
                .height(48.dp)
                .clip(shapes.pill)
                .background(colors.accent)
                .clickable(enabled = name.isNotBlank()) {
                    onEvent(EditorEvent.SaveBrandPreset(name, state.style))
                    name = ""
                }
                .padding(horizontal = spacing.lg),
            contentAlignment = Alignment.Center,
        ) {
            Text("Save brand preset", style = type.labelLarge, color = colors.onAccent)
        }
        Note("One renderer draws the preview and the export, so a preset you pick here is the one that ships.")
    }
}

@Composable
private fun TranslateTool(state: EditorUiState) {
    val caption = state.activeCaption ?: run {
        Note("Select a caption to translate it.")
        return
    }
    val stale = caption.flags.contains(CaptionFlag.STALE_TRANSLATION)

    Row(horizontalArrangement = Arrangement.spacedBy(QalTheme.spacing.md)) {
        Pane(title = "Source", body = caption.text, modifier = Modifier.weight(1f))
        Pane(
            title = if (stale) "Translation (stale)" else "Translation",
            body = caption.translation ?: "No translation yet",
            modifier = Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(QalTheme.spacing.sm))
    Note("Editing the source marks the translation stale; a manual edit is never overwritten without asking.")
}

@Composable
private fun ExportTool(state: EditorUiState, onExport: () -> Unit, onTranscribe: () -> Unit) {
    val formats = listOf("MP4", "SRT", "VTT")
    var selected by remember { mutableStateOf(formats.first()) }

    Row(horizontalArrangement = Arrangement.spacedBy(QalTheme.spacing.sm)) {
        formats.forEach { format ->
            Box(
                modifier = Modifier
                    .clip(QalTheme.shapes.chip)
                    .background(if (format == selected) QalTheme.colors.accent else QalTheme.colors.surfaceVariant)
                    .clickable { selected = format }
                    .padding(horizontal = QalTheme.spacing.lg, vertical = QalTheme.spacing.sm),
            ) {
                Text(
                    text = format,
                    style = QalTheme.type.labelLarge,
                    color = if (format == selected) QalTheme.colors.onAccent else QalTheme.colors.onSurface,
                )
            }
        }
    }
    Spacer(Modifier.height(QalTheme.spacing.md))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(QalTheme.shapes.card)
            .background(QalTheme.colors.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Export keeps ${state.project.width} × ${state.project.height}",
            style = QalTheme.type.bodyMedium,
            color = QalTheme.colors.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(QalTheme.spacing.sm))
    Box(
        modifier = Modifier
            .height(48.dp)
            .clip(QalTheme.shapes.pill)
            .border(1.dp, QalTheme.colors.outline, QalTheme.shapes.pill)
            .clickable(onClick = onTranscribe)
            .padding(horizontal = QalTheme.spacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Get captions",
            style = QalTheme.type.labelLarge,
            color = QalTheme.colors.onSurface,
        )
    }
    Spacer(Modifier.height(QalTheme.spacing.md))
    Box(
        modifier = Modifier
            .height(48.dp)
            .clip(QalTheme.shapes.pill)
            .background(QalTheme.colors.accent)
            .clickable(onClick = onExport)
            .padding(horizontal = QalTheme.spacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Text("Export MP4", style = QalTheme.type.labelLarge, color = QalTheme.colors.onAccent)
    }
    Spacer(Modifier.height(QalTheme.spacing.sm))
    Note("Export runs as a foreground job: you can leave the screen, and the progress ring becomes the result card.")
}

@Composable
private fun Pane(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(QalTheme.shapes.chip)
            .background(QalTheme.colors.surfaceVariant)
            .padding(QalTheme.spacing.md),
    ) {
        Text(title, style = QalTheme.type.labelSmall, color = QalTheme.colors.onSurfaceVariant)
        Spacer(Modifier.height(QalTheme.spacing.xs))
        Text(body, style = QalTheme.type.ethiopicBody, color = QalTheme.colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SmallButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit = {},
) {
    Box(
        modifier = Modifier
            .clip(QalTheme.shapes.pill)
            .background(QalTheme.colors.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = QalTheme.spacing.md, vertical = QalTheme.spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QalTheme.spacing.xs)) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = QalTheme.colors.onSurface)
            Text(label, style = QalTheme.type.labelLarge, color = QalTheme.colors.onSurface)
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = QalTheme.type.bodySmall, color = QalTheme.colors.onSurfaceVariant)
}