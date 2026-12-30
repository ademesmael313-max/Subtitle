package com.qal.billing

/**
 * The state of an in-app data-deletion request.
 *
 * Kept separate from [BillingViewModel.UiState] because a deletion is a one-off
 * action with a result the user needs to read, not a field on the balance screen.
 *
 * The states are deliberately coarse. There is no "partially deleted": either the
 * server confirmed what it removed, or it did not, and showing the exact counts
 * that came back is more honest than summarising them.
 */
sealed interface DataDeletionState {

    /** Nothing has been requested yet. */
    data object Idle : DataDeletionState

    /** The request is in flight. The UI disables the control so it cannot be re-fired. */
    data object Running : DataDeletionState

    /** The server confirmed what it removed. */
    data class Done(val summary: String) : DataDeletionState

    /**
     * The request failed, or the server did not confirm.
     *
     * This must never be shown as success: a user who believes their data is gone
     * when it is not has been told something false by the app.
     */
    data object Failed : DataDeletionState
}
