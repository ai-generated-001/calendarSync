package com.calendarsync.app.sync.worker

import android.content.Context
import android.provider.CalendarContract
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    fun enqueueOneTimeSync() {
        val request = OneTimeWorkRequestBuilder<CalendarSyncWorker>()
            .setConstraints(networkConnectedConstraint())
            .build()
        workManager.enqueueUniqueWork(
            UNIQUE_ONE_TIME_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun schedulePeriodicSync(intervalMinutes: Long = 30L, replaceExisting: Boolean = true) {
        val safeInterval = intervalMinutes.coerceAtLeast(15L)
        val request = PeriodicWorkRequestBuilder<CalendarSyncWorker>(safeInterval, TimeUnit.MINUTES)
            .setConstraints(networkConnectedConstraint())
            .build()
        val policy = if (replaceExisting) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            policy,
            request,
        )
    }

    fun scheduleLocalChangeTrigger() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true)
            .setTriggerContentUpdateDelay(5, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(60, TimeUnit.SECONDS)
            .build()

        val request = OneTimeWorkRequestBuilder<CalendarSyncWorker>()
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_CONTENT_TRIGGER_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private fun networkConnectedConstraint(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    companion object {
        const val UNIQUE_ONE_TIME_WORK = "calendar_sync_manual"
        const val UNIQUE_PERIODIC_WORK = "calendar_sync_periodic"
        const val UNIQUE_CONTENT_TRIGGER_WORK = "calendar_sync_content_trigger"
    }
}
