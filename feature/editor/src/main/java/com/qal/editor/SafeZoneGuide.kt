package com.qal.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme

/**
 * Where the platform's own UI will sit on top of the video.
 *
 * Reels and TikTok overlay a caption block, a progress bar and an action rail, so
 * text drawn into those bands gets covered in the feed even though it looks fine
 * in the editor. The guide is a preview aid only: the renderer will clamp caption
 * placement to the safe rect in phase 4.
 */
enum class SafeZonePreset(
    val label: String,
    val topFraction: Float,
    val bottomFraction: Float,
    val startFraction: Float,
    val endFraction: Float,
) {
    REELS("Reels", topFraction = 0.14f, bottomFraction = 0.20f, startFraction = 0.06f, endFraction = 0.06f),
    TIKTOK("TikTok", topFraction = 0.10f, bottomFraction = 0.25f, startFraction = 0.06f, endFraction = 0.14f),
    NONE("Off", 0f, 0f, 0f, 0f),
}

@Composable
fun SafeZoneGuide(
    preset: SafeZonePreset,
    modifier: Modifier = Modifier,
) {
    if (preset == SafeZonePreset.NONE) return
    val type = QalTheme.type

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scrim = Color.Black.copy(alpha = 0.38f)
            val line = Color.White.copy(alpha = 0.55f)
            val strokeWidth = 1.5.dp.toPx()

            val top = size.height * preset.topFraction
            val bottom = size.height * (1f - preset.bottomFraction)
            val start = size.width * preset.startFraction
            val end = size.width * (1f - preset.endFraction)

            drawRect(color = scrim, size = androidx.compose.ui.geometry.Size(size.width, top))
            drawRect(
                color = scrim,
                topLeft = Offset(0f, bottom),
                size = androidx.compose.ui.geometry.Size(size.width, size.height - bottom),
            )
            drawRect(color = scrim, size = androidx.compose.ui.geometry.Size(start, size.height))
            drawRect(
                color = scrim,
                topLeft = Offset(end, 0f),
                size = androidx.compose.ui.geometry.Size(size.width - end, size.height),
            )

            val dash = PathEffect.dashedPathEffect(floatArrayOf(12f, 8f), 0f)
            drawLine(
                color = line,
                start = Offset(0f, top),
                end = Offset(size.width, top),
                strokeWidth = strokeWidth,
                pathEffect = dash,
            )
            drawLine(
                color = line,
                start = Offset(0f, bottom),
                end = Offset(size.width, bottom),
                strokeWidth = strokeWidth,
                pathEffect = dash,
            )
            drawLine(
                color = line,
                start = Offset(end, 0f),
                end = Offset(end, size.height),
                strokeWidth = strokeWidth,
                pathEffect = dash,
            )
        }

        Text(
            text = "${preset.label} safe area",
            style = type.labelSmall,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp, start = 6.dp),
        )
    }
}
