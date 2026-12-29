package com.qal.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme
import com.qal.model.EditorTool

/**
 * The editor's five tools, in thumb reach at the bottom of the screen.
 *
 * Each target is at least 48 dp tall (the accessibility minimum) and the
 * selected tool is filled with the accent rather than underlined, so the state
 * reads at a glance in a dark editor.
 */
@Composable
fun ToolDock(
    openTool: EditorTool?,
    onToolSelected: (EditorTool) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val shapes = QalTheme.shapes
    val spacing = QalTheme.spacing

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(QalTheme.sizes.dockHeight)
            .background(colors.surface)
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        EditorTool.entries.forEach { tool ->
            val selected = tool == openTool
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shapes.chip)
                    .background(if (selected) colors.accent else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onToolSelected(tool) }
                    .padding(vertical = spacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = tool.icon,
                    contentDescription = tool.label,
                    tint = if (selected) colors.onAccent else colors.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = tool.label,
                    style = QalTheme.type.labelSmall,
                    color = if (selected) colors.onAccent else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Core Material icons only, so the module needs no icon-extended dependency. */
private val EditorTool.icon: ImageVector
    get() = when (this) {
        EditorTool.TEXT -> Icons.Filled.Edit
        EditorTool.TIMING -> Icons.Filled.PlayArrow
        EditorTool.STYLE -> Icons.Filled.Star
        EditorTool.TRANSLATE -> Icons.Filled.Send
        EditorTool.EXPORT -> Icons.Filled.Share
    }
