package com.calendarsync.app.sync.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.calendarsync.app.sync.engine.CalendarSyncEngine
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class CalendarSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncEngine: CalendarSyncEngine,
    private val syncScheduler: SyncScheduler,
    private val notificationHelper: SyncNotificationHelper,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val results = syncEngine.syncAllEnabledMappings(dryRun = false)
            val failed = results.filter { !it.success }
            when {
                failed.isEmpty() -> Result.success()
                failed.any { it.errorMessage?.contains("Not signed in", ignoreCase = true) == true } -> {
                    notificationHelper.notifyError(
                        title = "CalendarSync: Sign-in required",
                        message = "Your Google session expired or is missing. Open CalendarSync to sign in again.",
                    )
                    Result.failure()
                }
                else -> {
                    if (runAttemptCount >= 2) {
                        notificationHelper.notifyError(
                            title = "CalendarSync failed",
                            message = failed.first().errorMessage ?: "Check Sync Logs for details.",
                        )
                    }
                    Result.retry()
                }
            }
        } catch (t: Throwable) {
            if (runAttemptCount >= 2) {
                notificationHelper.notifyError(
                    title = "CalendarSync failed",
                    message = t.message ?: "Unexpected sync error.",
                )
            }
            Result.retry()
        } finally {
            // Re-arm ContentUri trigger after each run so future OS calendar edits trigger sync.
            syncScheduler.scheduleLocalChangeTrigger()
        }
    }
}
