package com.qal.imports

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hands a clip that arrived through the share sheet to the import screen.
 *
 * The activity receives the intent before any composable exists, and the import
 * screen's ViewModel is created later, so the clip has to wait somewhere. This is
 * a one-slot inbox: the first consumer takes it, which prevents the same video
 * being imported twice when the screen is recreated.
 */
@Singleton
class ShareInbox @Inject constructor() {
    @Volatile
    var pending: ShareIntake.SharedClip? = null

    fun take(): ShareIntake.SharedClip? {
        val clip = pending
        pending = null
        return clip
    }
}
