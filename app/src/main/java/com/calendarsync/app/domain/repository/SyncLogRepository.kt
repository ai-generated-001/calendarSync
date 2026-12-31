package com.calendarsync.app.domain.repository

import com.calendarsync.app.domain.model.SyncResult
import kotlinx.coroutines.flow.Flow

data class SyncLogEntry(
    val id: Long,
    val mappingId: Long?,
    val timestampEpochMs: Long,
    val success: Boolean,
    val summary: String,
    val errorDetail: String? = null,
)

interface SyncLogRepository {
    fun observeRecentLogs(limit: Int = 50): Flow<List<SyncLogEntry>>
    suspend fun record(result: SyncResult, summary: String)
}
