package com.qal.app

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.qal.design.theme.QalTheme

/**
 * The Create button morphs into the import sheet.
 *
 * The circle that was the button grows into the sheet: size, corner radius and
 * colour all interpolate on one progress value, and the sheet content fades in
 * only after the shape has settled, so the eye follows the object rather than a
 * new screen appearing.
 *
 * Because progress is a single `Animatable`, a tap during the animation simply
 * retargets it — the transition is interruptible.
 */
@Composable
fun CreateMorphSheet(onDismiss: () -> Unit) {
    val colors = QalTheme.colors
    val progress = androidx.compose.runtime.remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        progress.animateTo(1f, QalTheme.motion.emphasized(400))
    }

    val p = progress.value

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim.copy(alpha = colors.scrim.alpha * p))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val sheetWidth = lerp(72.dp, maxWidth - 16.dp, p)
        val sheetHeight = lerp(72.dp, 380.dp, p)
        val corner = lerp(36.dp, 32.dp, p)

        Box(
            modifier = Modifier
                .padding(bottom = 16.dp)
                .size(width = sheetWidth, height = sheetHeight)
                .clip(RoundedCornerShape(corner))
                .background(if (p < 0.5f) colors.accent else colors.surface)
                .clickable(enabled = p > 0.9f) { },
            contentAlignment = Alignment.TopCenter,
        ) {
            if (p < 0.55f) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = colors.onAccent,
                        modifier = Modifier.size(28.dp),
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(QalTheme.spacing.xl)
                        .alpha(((p - 0.55f) / 0.45f).coerceIn(0f, 1f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    RowHeader()
                    Spacer(Modifier.height(QalTheme.spacing.xl))
                    Text(
                        text = "New clip",
                        style = QalTheme.type.titleLarge,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(QalTheme.spacing.xs))
                    Text(
                        text = "Import a clip from your gallery, or share one into Qal.",
                        style = QalTheme.type.bodyMedium,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(QalTheme.spacing.xl))
                    ImportRow(icon = Icons.Default.Add, label = "Choose from gallery")
                    Spacer(Modifier.height(QalTheme.spacing.sm))
                    ImportRow(icon = Icons.Default.Share, label = "Paste a shared clip")
                }
            }
        }
    }
}

@Composable
private fun RowHeader() {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Close",
            tint = QalTheme.colors.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun ImportRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(QalTheme.shapes.chip)
            .background(QalTheme.colors.surfaceVariant)
            .padding(QalTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QalTheme.spacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = QalTheme.colors.accent, modifier = Modifier.size(20.dp))
        Text(label, style = QalTheme.type.bodyLarge, color = QalTheme.colors.onSurface)
    }
}
