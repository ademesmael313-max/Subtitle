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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qal.billing.BalanceCard
import com.qal.billing.DataDeletionState
import com.qal.billing.BillingViewModel
import com.qal.billing.Receipt
import com.qal.billing.TopUpSheet
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.qal.design.theme.QalTheme

/** Opens a hosted checkout in the user's browser. */
@Composable
private fun rememberCheckoutLauncher(): (String) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) {
        { url: String ->
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }
}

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

    val billing: BillingViewModel = hiltViewModel()
    val billingState by billing.state.collectAsStateWithLifecycle()
    val deletion by billing.dataDeletion.collectAsStateWithLifecycle()
    var showTopUp by remember { mutableStateOf(false) }
    var showDeleteData by remember { mutableStateOf(false) }
    val checkoutLauncher = rememberCheckoutLauncher()
    LaunchedEffect(Unit) { billing.refresh() }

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
            BalanceCard(
                balance = billingState.balance,
                onTopUp = { showTopUp = true },
            )
            billingState.lastReceipt?.let { receipt ->
                Spacer(Modifier.height(spacing.sm))
                Receipt(payment = receipt, locale = "en")
            }
            MeRow(title = "Brand kit", subtitle = "Noto Sans · coral accent")
            MeRow(title = "Settings", subtitle = "English · dark follows system")

            // Data deletion. Two taps: the row opens a confirmation, because an
            // irreversible action reached by a single accidental tap is a bug, not
            // a convenience. Play requires the ability to delete in-app.
            MeRow(title = "Delete my data", subtitle = "Removes your jobs, captions and uploaded audio") {
                showDeleteData = true
            }
            (deletion as? DataDeletionState.Done)?.let { done ->
                Text(
                    text = done.summary,
                    style = type.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
                )
            }
            if (deletion is DataDeletionState.Failed) {
                Text(
                    text = "Could not delete your data. Nothing was removed — try again.",
                    style = type.bodySmall,
                    color = colors.error,
                    modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
                )
            }

            if (showDeleteData) {
                AlertDialog(
                    onDismissRequest = { showDeleteData = false },
                    title = { Text("Delete my data?") },
                    text = {
                        Text(
                            "This removes your transcription jobs, captions and uploaded " +
                                "audio from the server immediately. It cannot be undone. " +
                                "Your projects and edits on this phone are not affected.",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showDeleteData = false
                                billing.deleteData()
                            },
                        ) { Text("Delete") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteData = false }) { Text("Cancel") }
                    },
                )
            }

            if (showTopUp) {
                TopUpSheet(
                    products = billingState.products,
                    onSelect = { product ->
                        showTopUp = false
                        billing.purchase(product.id, checkoutLauncher)
                    },
                    onDismiss = { showTopUp = false },
                )
            }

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
private fun MeRow(
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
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
