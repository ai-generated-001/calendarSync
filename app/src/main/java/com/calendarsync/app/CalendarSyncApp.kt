package com.calendarsync.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.calendarsync.app.data.local.prefs.SyncPreferencesDataSource
import com.calendarsync.app.sync.worker.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class CalendarSyncApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var syncScheduler: SyncScheduler

    @Inject
    lateinit var prefsDataSource: SyncPreferencesDataSource

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            val settings = prefsDataSource.settings.first()
            syncScheduler.schedulePeriodicSync(
                intervalMinutes = settings.periodicIntervalMinutes.toLong(),
                replaceExisting = false,
            )
            syncScheduler.scheduleLocalChangeTrigger()
        }
    }
}
