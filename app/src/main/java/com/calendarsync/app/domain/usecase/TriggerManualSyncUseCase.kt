package com.calendarsync.app.domain.usecase

import com.calendarsync.app.sync.worker.SyncScheduler
import javax.inject.Inject

class TriggerManualSyncUseCase @Inject constructor(
    private val syncScheduler: SyncScheduler,
) {
    operator fun invoke() {
        syncScheduler.enqueueOneTimeSync()
    }
}
