package com.qal.app

import android.app.Application

/**
 * Application entry point.
 *
 * Hilt is intentionally not wired yet: phase 2 has no repositories, no database
 * and no network layer, so there is nothing to inject. It lands with the data
 * layer in phase 3, together with the KSP plugin and its version alignment.
 */
class QalApplication : Application()
