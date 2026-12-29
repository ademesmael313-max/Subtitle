package com.qal.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.qal.design.theme.QalTheme
import com.qal.model.SampleData

/**
 * The finished-export destination.
 *
 * The progress ring that wrapped the thumbnail during render becomes this card,
 * which is why the card keeps the same gradient and radius as the project card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    exportId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes
    val export = SampleData.export

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("Export ready", style = type.titleLarge, color = colors.onBackground) },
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
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(shapes.card)
                    .background(Brush.linearGradient(listOf(Color(0xFFFF6B3D), Color(0xFF3A3027)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = export.language.nativeName,
                    style = QalTheme.type.ethiopicTitle,
                    color = Color.White,
                )
            }

            Column {
                Text(export.fileName, style = type.titleMedium, color = colors.onSurface)
                Text(
                    text = "${export.durationMs / 1000} s · 1080×1920 · burned-in captions",
                    style = type.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                ActionButton(label = "Open in gallery", icon = Icons.Default.Share)
                ActionButton(label = "Share", icon = Icons.Default.Share)
            }

            Spacer(Modifier.height(spacing.xl))
            Text(
                text = "Export $exportId is stored on this device. SRT and VTT versions are available from the Export tool.",
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActionButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        modifier = Modifier
            .clip(QalTheme.shapes.pill)
            .background(QalTheme.colors.surfaceVariant)
            .clickable { }
            .padding(horizontal = QalTheme.spacing.lg, vertical = QalTheme.spacing.md),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QalTheme.spacing.sm),
        ) {
            Icon(icon, contentDescription = null, tint = QalTheme.colors.onSurface)
            Text(label, style = QalTheme.type.labelLarge, color = QalTheme.colors.onSurface)
        }
    }
}
