package com.qal.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application entry point.
 *
 * Hilt owns the database, repositories, settings and the player factory. The worker
 * factory is supplied to WorkManager so `@HiltWorker` export jobs get their
 * dependencies injected instead of reaching for a service locator.
 */
@HiltAndroidApp
class QalApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
