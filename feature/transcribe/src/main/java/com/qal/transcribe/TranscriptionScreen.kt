package com.qal.transcribe

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qal.design.theme.QalMotionPolicy
import com.qal.design.theme.QalTheme
import com.qal.model.LanguageTag

/**
 * Choose the spoken and caption language, see what the upload will cost in bytes,
 * and watch the job run.
 *
 * The waveform sweep is the one piece of decoration here, and it is honest
 * decoration: it runs only while a job is actually in flight, and it collapses to a
 * static bar under reduced motion rather than animating for its own sake.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscriptionScreen(
    projectId: String,
    sourceUri: String,
    onDone: () -> Unit,
    onOpenBilling: () -> Unit,
) {
    val viewModel: TranscriptionViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val spacing = QalTheme.spacing
    val motion = QalTheme.motion

    viewModel.bind(projectId, sourceUri)

    Column(Modifier.fillMaxWidth().padding(spacing.lg)) {
        Text("Captions", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(spacing.md))

        Text("Spoken language", style = MaterialTheme.typography.labelLarge)
        LanguageRow(
            selected = if (state.autoDetect) null else state.spokenLanguage,
            onSelect = { viewModel.selectSpokenLanguage(it) },
        )
        // One accessibility node, not three: without merging, TalkBack reads the
        // switch as "on/off" with no idea what it controls. The row is toggleable
        // so the large label is the touch target, and the switch's own
        // onCheckedChange is null so it is not announced twice.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = state.autoDetect,
                    role = Role.Switch,
                    onValueChange = { viewModel.toggleAutoDetect() },
                ),
        ) {
            Switch(
                checked = state.autoDetect,
                onCheckedChange = null,
            )
            Spacer(Modifier.width(spacing.sm))
            Text("Detect automatically")
        }

        Spacer(Modifier.height(spacing.md))
        Text("Caption language", style = MaterialTheme.typography.labelLarge)
        LanguageRow(selected = state.captionLanguage, onSelect = { viewModel.selectCaptionLanguage(it) })

        Spacer(Modifier.height(spacing.lg))
        WaveformSweep(active = state.stage in ACTIVE_STAGES, policy = motion)

        Spacer(Modifier.height(spacing.sm))
        Text(
            text = "Uploads about ${formatSize(state.estimatedUploadBytes)} of compressed audio. The video never leaves this device.",
            style = MaterialTheme.typography.bodySmall,
        )

        Spacer(Modifier.height(spacing.lg))

        // The cost is shown before the button, not after the charge. When the
        // backend could not be reached the text says "cost unknown" rather than
        // implying the job is free.
        if (state.stage == TranscriptionViewModel.Stage.Idle) {
            val cost = state.estimatedCredits
            Text(
                text = when {
                    cost == null -> "Cost unknown until the server is reached"
                    cost == 0 -> "This job is free"
                    else -> "Costs about $cost credit${if (cost == 1) "" else "s"}"
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }

        when (state.stage) {
            TranscriptionViewModel.Stage.Idle -> Button(
                onClick = { viewModel.start() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Transcribe") }

            TranscriptionViewModel.Stage.Preparing,
            TranscriptionViewModel.Stage.Uploading,
            TranscriptionViewModel.Stage.Transcribing,
            TranscriptionViewModel.Stage.Translating -> {
                ProgressRow(state)
            }

            TranscriptionViewModel.Stage.Ready -> Button(
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open captions") }

            TranscriptionViewModel.Stage.Failed -> {
                Text(
                    text = state.errorMessage ?: "Transcription failed",
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(spacing.sm))
                Button(onClick = { viewModel.start() }) { Text("Try again") }
            }
        }
    }

    // Phase 7: the low-credit sheet was written in phase 6 but never shown. It is
    // shown here, at the moment the job cannot start, with the amount needed and
    // the amount available — the two numbers that decide the outcome.
    state.creditBlock?.let { block ->
        ModalBottomSheet(onDismissRequest = { viewModel.dismissCreditBlock() }) {
            com.qal.billing.LowCreditSheet(
                needed = block.needed,
                available = block.available,
                onTopUp = { viewModel.dismissCreditBlock(); onOpenBilling() },
                onKeepEditing = { viewModel.dismissCreditBlock(); onDone() },
            )
        }
    }
}

private val ACTIVE_STAGES = setOf(
    TranscriptionViewModel.Stage.Preparing,
    TranscriptionViewModel.Stage.Uploading,
    TranscriptionViewModel.Stage.Transcribing,
    TranscriptionViewModel.Stage.Translating,
)

@Composable
private fun LanguageRow(selected: String?, onSelect: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(LanguageTag.entries) { language ->
            val isSelected = language.code == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(20.dp),
                    )
                    .clickable { onSelect(language.code) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text = language.nativeName,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun ProgressRow(state: TranscriptionViewModel.UiState) {
    Column(Modifier.fillMaxWidth()) {
        Text(state.stage.label, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(state.percent / 100f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text("${state.percent}%", style = MaterialTheme.typography.bodySmall)
    }
}

private val TranscriptionViewModel.Stage.label: String
    get() = when (this) {
        TranscriptionViewModel.Stage.Preparing -> "Preparing audio"
        TranscriptionViewModel.Stage.Uploading -> "Uploading"
        TranscriptionViewModel.Stage.Transcribing -> "Transcribing"
        TranscriptionViewModel.Stage.Translating -> "Translating"
        else -> ""
    }

/**
 * A static waveform with a light sweep travelling across it while a job runs.
 *
 * Under reduced motion the sweep is removed and the bar stays still: the motion is
 * a progress affordance, not decoration, so a static bar carries the same
 * information without the movement.
 */
@Composable
private fun WaveformSweep(active: Boolean, policy: QalMotionPolicy) {
    val bars = 48
    val transition = rememberInfiniteTransition(label = "waveform")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep",
    )
    val position = if (active && !policy.reducedMotion) sweep else 0.5f

    Row(
        Modifier.fillMaxWidth().height(48.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(bars) { index ->
            val distance = kotlin.math.abs(index / bars.toFloat() - position)
            val lit = distance < 0.08f && active
            Box(
                Modifier
                    .width(3.dp)
                    .height((8 + (index % 7) * 5).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (lit) {
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.primaryContainer,
                                )
                            )
                        } else {
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                    MaterialTheme.colorScheme.surfaceVariant,
                                )
                            )
                        }
                    ),
            )
        }
    }
}

private fun formatSize(bytes: Long): String {
    val kb = bytes / 1024.0
    return if (kb >= 1024) String.format("%.1f MB", kb / 1024.0) else String.format("%.0f KB", kb)
}
