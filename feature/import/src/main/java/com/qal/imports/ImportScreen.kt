@file:OptIn(ExperimentalMaterial3Api::class)

package com.qal.imports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme
import com.qal.model.ImportFailureReason
import com.qal.model.LanguageTag

/**
 * Create / import.
 *
 * The Photo Picker is used instead of a storage permission: it needs no runtime
 * permission, works on every API 26+ device through the backported picker, and
 * returns a URI the app can read for this task. The copy into app storage is what
 * makes the clip durable, not the picker.
 */
@Composable
fun ImportScreen(
    state: ImportUiState,
    language: LanguageTag,
    onLanguageChange: (LanguageTag) -> Unit,
    onClipPicked: (android.net.Uri) -> Unit,
    onOpenProject: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onClipPicked(uri)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("New clip", style = type.titleLarge, color = colors.onBackground) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.onSurface)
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
                .verticalScroll(rememberScrollState())
                .padding(spacing.lg),
        ) {
            Text("Spoken language", style = type.labelLarge, color = colors.onSurfaceVariant)
            Row(
                modifier = Modifier.padding(top = spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                LanguageTag.entries.forEach { tag ->
                    val selected = tag == language
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(if (selected) colors.accent else colors.surfaceVariant)
                            .clickable { onLanguageChange(tag) }
                            .padding(horizontal = spacing.md, vertical = spacing.sm),
                    ) {
                        Text(
                            text = tag.nativeName,
                            style = if (tag.isEthiopic) type.ethiopicBody else type.labelLarge,
                            color = if (selected) colors.onAccent else colors.onSurface,
                        )
                    }
                }
            }

            Spacer(Modifier.height(spacing.xl))

            when (state) {
                is ImportUiState.Idle -> {
                    PickCard(
                        title = "Choose a clip",
                        subtitle = "Up to 3 minutes, MP4 or MOV, with sound",
                        icon = Icons.Default.PlayArrow,
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                    )
                    Spacer(Modifier.height(spacing.md))
                    PickCard(
                        title = "Share a clip into Qal",
                        subtitle = "Use your gallery's Share button and pick Qal",
                        icon = Icons.Default.Share,
                        onClick = { },
                    )
                }

                is ImportUiState.Working -> {
                    Text(stageLabel(state.stage), style = type.bodyLarge, color = colors.onSurface)
                    Spacer(Modifier.height(spacing.sm))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp).clip(shapes.pill))
                    Spacer(Modifier.height(spacing.sm))
                    Text(
                        text = "The video stays on this device. Only the audio is sent for transcription.",
                        style = type.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }

                is ImportUiState.Failed -> {
                    Text("Could not import this clip", style = type.titleMedium, color = colors.onSurface)
                    Spacer(Modifier.height(spacing.xs))
                    Text(failureMessage(state.failure.reason), style = type.bodyMedium, color = colors.warning)
                    Spacer(Modifier.height(spacing.md))
                    PickCard(
                        title = "Try another clip",
                        subtitle = "Pick a shorter clip, or one with an audio track",
                        icon = Icons.Default.PlayArrow,
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                    )
                    Spacer(Modifier.height(spacing.sm))
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.surfaceVariant)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = spacing.lg, vertical = spacing.md),
                    ) {
                        Text("Reset", style = type.labelLarge, color = colors.onSurface)
                    }
                }

                is ImportUiState.Imported -> {
                    Text("Clip is ready", style = type.titleMedium, color = colors.onSurface)
                    Spacer(Modifier.height(spacing.xs))
                    Text(
                        text = "Captions are on the timeline. Open the editor to adjust timing and wording.",
                        style = type.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(spacing.lg))
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.accent)
                            .clickable { onOpenProject(state.projectId) }
                            .padding(horizontal = spacing.xl, vertical = spacing.md),
                    ) {
                        Text("Open editor", style = type.labelLarge, color = colors.onAccent)
                    }
                }
            }
        }
    }
}

@Composable
private fun PickCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.card)
            .background(colors.surface)
            .clickable(onClick = onClick)
            .padding(spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = colors.accent)
        }
        Column {
            Text(title, style = type.titleMedium, color = colors.onSurface)
            Text(subtitle, style = type.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Start)
        }
    }
}

private fun stageLabel(stage: ImportUiState.Stage): String = when (stage) {
    ImportUiState.Stage.PROBING -> "Checking the clip…"
    ImportUiState.Stage.COPYING -> "Saving a copy on this device…"
    ImportUiState.Stage.CAPTIONING -> "Writing captions…"
}

@Composable
private fun failureMessage(reason: ImportFailureReason): String = when (reason) {
    ImportFailureReason.TOO_LONG -> "This clip is longer than the 3 minute limit. Change the limit in Settings, or trim it first."
    ImportFailureReason.UNSUPPORTED_FORMAT -> "This file is not a video Qal can read. Try MP4, MOV or WebM."
    ImportFailureReason.NO_AUDIO_TRACK -> "This clip has no audio track, so there is nothing to caption."
    ImportFailureReason.NOT_ENOUGH_STORAGE -> "Not enough free space to keep a copy of this clip. Free up some space and try again."
    ImportFailureReason.UNREADABLE -> "Qal could not read this file. Try importing it again."
    ImportFailureReason.EMPTY -> "This file is empty."
}
