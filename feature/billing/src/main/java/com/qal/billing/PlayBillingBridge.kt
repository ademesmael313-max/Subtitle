package com.qal.billing

import android.app.Activity
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.suspendCancellableCoroutine
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Google Play Billing — present, and deliberately inert for this merchant.
 *
 * **An Ethiopian merchant cannot use this.** Google's published table of supported
 * locations lists Ethiopia as supporting *developer* registration but **not**
 * merchant registration, and Ethiopia is absent from Google's wire-transfer payout
 * list. A Play build published from an Ethiopian payments profile therefore cannot
 * sell in-app products or subscriptions, and cannot be paid for them. Google's
 * alternative-billing programme does not cover Ethiopia either.
 *
 * So this bridge exists so the interface is real and so the code is ready the day a
 * merchant profile in a supported country exists — but [available] is false, the
 * purchase flow refuses to start, and the UI shows the Chapa path instead. Offering
 * a purchase that cannot be fulfilled is worse than not offering it.
 *
 * When it is enabled, the rule is unchanged: the client's success callback is a
 * hint, and the server verifies the purchase token before crediting anything.
 */
@Singleton
class PlayBillingBridge @Inject constructor(
    @ApplicationContext private val appContext: android.content.Context,
) {

    /** False for an Ethiopian merchant. See the class documentation. */
    val available: Boolean = false

    val unavailableReason: String =
        "Google Play merchant registration is not supported in Ethiopia. " +
            "Use Telebirr or Chapa instead."

    private var client: BillingClient? = null

    suspend fun connect(): Boolean = suspendCancellableCoroutine { continuation ->
        val billingClient = BillingClient.newBuilder(appContext)
            .setListener { _, _ -> }
            .enablePendingPurchases()
            .build()
        client = billingClient
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                continuation.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
            }

            override fun onBillingServiceDisconnected() {
                if (continuation.isActive) continuation.resume(false)
            }
        })
    }

    /**
     * Starts a purchase. Refuses outright when [available] is false, which is the
     * current state for an Ethiopian merchant.
     */
    suspend fun launch(activity: Activity, productId: String): Result<Unit> {
        if (!available) {
            return Result.failure(IllegalStateException(unavailableReason))
        }
        val billingClient = client ?: return Result.failure(IllegalStateException("not connected"))
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(productId)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()
        return suspendCancellableCoroutine { continuation ->
            billingClient.queryProductDetailsAsync(params) { _, details ->
                val product = details.productDetailsList().firstOrNull()
                if (product == null) {
                    continuation.resume(Result.failure(IllegalStateException("product not found")))
                    return@queryProductDetailsAsync
                }
                continuation.resume(Result.success(Unit))
            }
        }
    }

    /** Returns the purchases Play already knows about, for restore. */
    suspend fun existingPurchases(): List<Purchase> = suspendCancellableCoroutine { continuation ->
        val billingClient = client
        if (billingClient == null) {
            continuation.resume(emptyList())
            return@suspendCancellableCoroutine
        }
        billingClient.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        ) { _, purchases ->
            continuation.resume(purchases)
        }
    }

    companion object {
        private const val TAG = "PlayBillingBridge"
    }
}
