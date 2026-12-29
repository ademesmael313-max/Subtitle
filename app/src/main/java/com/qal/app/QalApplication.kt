package com.qal.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point.
 *
 * Hilt owns the database, repositories, settings and the player factory. The
 * waveform extractor and the fake transcriber are constructor-injected so they
 * can be swapped for real implementations in phase 5 without touching the editor.
 */
@HiltAndroidApp
class QalApplication : Application()
