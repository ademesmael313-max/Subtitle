package com.qal.billing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Credits and purchases.
 *
 * The balance shown here is whatever the server says. The view model never adds,
 * subtracts or rounds it, because a client that can compute a balance is a client
 * that can be persuaded to compute a larger one.
 */
@HiltViewModel
class BillingViewModel @Inject constructor(
    private val api: BillingApi,
    private val play: PlayBillingBridge,
) : ViewModel() {

    data class UiState(
        val balance: BillingApi.Balance? = null,
        val products: List<BillingApi.Product> = emptyList(),
        val payments: List<BillingApi.Payment> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null,
        val lastReceipt: BillingApi.Payment? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** True when this build has a usable payment path. */
    val playBillingAvailable: Boolean get() = play.available
    val playBillingReason: String get() = play.unavailableReason

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val balance = api.balance()
            val products = api.catalogue()
            val payments = api.history()
            _state.update {
                it.copy(
                    balance = balance,
                    products = products,
                    payments = payments,
                    loading = false,
                    error = if (balance == null) "could not load balance" else null,
                )
            }
        }
    }

    /**
     * Starts a purchase and verifies it.
     *
     * The checkout URL is opened in the user's browser (Chapa's hosted page). When
     * the user returns, [confirm] verifies the reference with the server — the
     * browser's redirect is not evidence of anything.
     */
    fun purchase(productId: String, onCheckoutUrl: (String) -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val checkout = api.checkout(productId)
            when {
                checkout.error == "provider_unavailable" ->
                    _state.update { it.copy(loading = false, error = checkout.reason ?: "payments unavailable") }
                checkout.checkoutUrl != null -> {
                    _state.update { it.copy(loading = false) }
                    onCheckoutUrl(checkout.checkoutUrl)
                }
                else -> _state.update { it.copy(loading = false, error = "could not start payment") }
            }
        }
    }

    /** Verifies a reference the user returned with. Credits only if the server agrees. */
    fun confirm(reference: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val credited = api.verify(reference)
            val payments = api.history()
            _state.update {
                it.copy(
                    loading = false,
                    payments = payments,
                    lastReceipt = payments.firstOrNull { p -> p.reference == reference },
                    error = if (credited) null else "payment not confirmed",
                )
            }
            refresh()
        }
    }
}
