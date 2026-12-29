package com.qal.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.qal.design.theme.QalTheme

/**
 * The Me place: credits, plan, brand kit and settings.
 *
 * Phase 2 shows the structure with sample numbers; the ledger and the brand kit
 * arrive in phases 6 and 7.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeScreen(
    onLeftHandedChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    var leftHanded by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { Text("Me", style = type.titleLarge, color = colors.onBackground) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            MeRow(
                title = "Credits",
                subtitle = "12 credits · 12 minutes of transcription",
            )
            MeRow(title = "Plan", subtitle = "Free trial")
            MeRow(title = "Brand kit", subtitle = "Noto Sans · coral accent")
            MeRow(title = "Settings", subtitle = "English · dark follows system")

            HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(vertical = spacing.sm))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { leftHanded = !leftHanded; onLeftHandedChange(leftHanded) }
                    .padding(horizontal = spacing.lg, vertical = spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Left-handed timeline",
                    style = type.bodyLarge,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = leftHanded, onCheckedChange = { leftHanded = it; onLeftHandedChange(it) })
            }

            Spacer(Modifier.height(spacing.xxl))
            Text(
                text = "Editing, restyling and re-exporting are always free.",
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = spacing.lg),
            )
        }
    }
}

@Composable
private fun MeRow(title: String, subtitle: String) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(title, style = type.bodyLarge, color = colors.onSurface)
            Text(subtitle, style = type.bodySmall, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(spacing.md))
    }
}
