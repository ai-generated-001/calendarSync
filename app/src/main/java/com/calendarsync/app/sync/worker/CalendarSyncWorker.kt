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
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val results = syncEngine.syncAllEnabledMappings()
            if (results.all { it.success }) Result.success() else Result.retry()
        } catch (t: Throwable) {
            Result.retry()
        }
    }
}
