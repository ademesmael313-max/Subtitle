package com.qal.model

/**
 * Supplies the backend session token.
 *
 * Lives in the shared model module rather than in `feature:transcribe` because
 * more than one feature needs it: transcription, billing and any future
 * account-dependent feature. Putting it in one feature forced the others to
 * depend on that feature, which created a dependency cycle the moment billing
 * started depending on transcription — the shape that would have made this
 * module graph unbuildable.
 *
 * Kept as an interface so the app can swap how it authenticates (today a dev
 * token issued by `/v1/tokens`; later a real account) without touching the
 * callers.
 */
interface TokenProvider {
    /** Returns a bearer token, or null when the user is not signed in. */
    fun token(): String?
}
