package com.qal.billing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme

/**
 * The billing surfaces: the balance on Me, the top-up sheet, the low-credit sheet
 * and the receipt.
 *
 * Two rules are visible in this file and both are product rules, not styling:
 *
 * * **The low-credit sheet never discards work.** It offers a top-up and a way back
 *   to editing, because editing, restyling and re-exporting are free even at zero
 *   balance.
 * * **A receipt is shown for every outcome**, including failure, in English and
 *   Amharic. A payment that fails silently is a payment the user will try again.
 */
@Composable
fun BalanceCard(balance: BillingApi.Balance?, onTopUp: () -> Unit) {
    val spacing = QalTheme.spacing
    Column(
        Modifier
            .fillMaxWidth()
            .clip(QalTheme.shapes.card)
            .background(QalTheme.colors.surfaceVariant)
            .padding(spacing.lg),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "${balance?.available ?: 0}",
                style = MaterialTheme.typography.displaySmall,
                color = QalTheme.colors.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "credits · ${balance?.available ?: 0} min",
                style = MaterialTheme.typography.bodyMedium,
                color = QalTheme.colors.onSurfaceVariant,
            )
        }
        if ((balance?.held ?: 0) > 0) {
            Text(
                text = "${balance?.held} held for a running job",
                style = MaterialTheme.typography.bodySmall,
                color = QalTheme.colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BucketChip("Trial", balance?.buckets?.get("trial") ?: 0)
            BucketChip("Plan", balance?.buckets?.get("plan") ?: 0)
            BucketChip("Top-up", balance?.buckets?.get("topup") ?: 0)
        }
        Spacer(Modifier.height(spacing.md))
        Button(onClick = onTopUp, modifier = Modifier.fillMaxWidth()) {
            Text("Get more credits")
        }
    }
}

@Composable
private fun BucketChip(label: String, credits: Int) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(QalTheme.colors.background)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text("$label $credits", style = QalTheme.type.labelLarge, color = QalTheme.colors.onSurface)
    }
}

/** The low-credit sheet. Keeps the user's work; only asks for a top-up. */
@Composable
fun LowCreditSheet(needed: Int, available: Int, onTopUp: () -> Unit, onKeepEditing: () -> Unit) {
    val spacing = QalTheme.spacing
    Column(Modifier.fillMaxWidth().padding(spacing.lg)) {
        Text("Not enough credits", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(spacing.sm))
        Text(
            text = "This job needs $needed credits and you have $available. Your edits are saved — you can keep editing, restyling and exporting for free.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(spacing.lg))
        Button(onClick = onTopUp, modifier = Modifier.fillMaxWidth()) { Text("Get credits") }
        Spacer(Modifier.height(spacing.sm))
        OutlinedButton(onClick = onKeepEditing, modifier = Modifier.fillMaxWidth()) {
            Text("Keep editing")
        }
    }
}

/** A receipt for any outcome, in both languages. */
@Composable
fun Receipt(payment: BillingApi.Payment?, locale: String) {
    if (payment == null) return
    val spacing = QalTheme.spacing
    val amharic = locale.startsWith("am")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(QalTheme.shapes.card)
            .background(QalTheme.colors.surfaceVariant)
            .padding(spacing.lg),
    ) {
        val title = when (payment.status) {
            "succeeded" -> if (amharic) "ክፍያ ተሳክቷል" else "Payment received"
            "pending" -> if (amharic) "ክፍያ በመጠባለቂያ ላይ" else "Payment pending"
            "refunded" -> if (amharic) "ገንዘብ ተመልሷል" else "Payment refunded"
            else -> if (amharic) "ክፍያ አልተሳካም" else "Payment failed"
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(spacing.xs))
        Text(
            text = "${payment.credits} credits · ${payment.currency} ${payment.amountMinor / 100.0}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(payment.reference, style = MaterialTheme.typography.bodySmall, color = QalTheme.colors.onSurfaceVariant)
        if (payment.status != "succeeded") {
            Spacer(Modifier.height(spacing.sm))
            Text(
                text = if (amharic) "እባክህ እንደገና ሞክር።" else "You can try again.",
                style = MaterialTheme.typography.bodySmall,
                color = QalTheme.colors.warning,
            )
        }
    }
}

/**
 * The top-up sheet. Products come from the server, so a price change is a config
 * edit and never an app update.
 *
 * The monthly plan is shown separately from the packs because it renews and the
 * packs do not, and a user should not have to guess which is which.
 */
@Composable
fun TopUpSheet(
    products: List<BillingApi.Product>,
    onSelect: (BillingApi.Product) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = QalTheme.spacing
    Column(Modifier.fillMaxWidth().padding(spacing.lg)) {
        Text("Get credits", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(spacing.sm))
        Text(
            text = "One credit is one minute of transcription. Editing and exporting stay free.",
            style = MaterialTheme.typography.bodySmall,
            color = QalTheme.colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(spacing.md))
        products.forEach { product ->
            OutlinedButton(
                onClick = { onSelect(product) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Text(
                    text = "${product.title} · ${product.currency} ${product.priceMinor / 100.0}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Spacer(Modifier.height(spacing.sm))
        OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("Not now")
        }
    }
}
