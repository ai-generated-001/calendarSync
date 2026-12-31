package com.calendarsync.app.data.repository

import com.calendarsync.app.data.local.db.dao.SyncLogDao
import com.calendarsync.app.data.local.db.entity.SyncLogEntity
import com.calendarsync.app.domain.model.SyncResult
import com.calendarsync.app.domain.repository.SyncLogEntry
import com.calendarsync.app.domain.repository.SyncLogRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncLogRepositoryImpl @Inject constructor(
    private val dao: SyncLogDao,
) : SyncLogRepository {

    override fun observeRecentLogs(limit: Int): Flow<List<SyncLogEntry>> =
        dao.observeRecent(limit).map { rows ->
            rows.map {
                SyncLogEntry(
                    id = it.id,
                    mappingId = it.mappingId,
                    timestampEpochMs = it.timestampEpochMs,
                    success = it.success,
                    summary = it.summary,
                    errorDetail = it.errorDetail,
                )
            }
        }

    override suspend fun record(result: SyncResult, summary: String) {
        dao.insert(
            SyncLogEntity(
                mappingId = result.mappingId,
                timestampEpochMs = System.currentTimeMillis(),
                success = result.success,
                summary = summary,
                errorDetail = result.errorMessage,
            ),
        )
    }
}
