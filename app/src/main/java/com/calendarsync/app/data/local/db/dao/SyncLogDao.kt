package com.calendarsync.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.calendarsync.app.data.local.db.entity.SyncLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncLogDao {
    @Query("SELECT * FROM sync_logs ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SyncLogEntity>>

    @Insert
    suspend fun insert(entity: SyncLogEntity): Long

    @Query("DELETE FROM sync_logs WHERE timestampEpochMs < :olderThanEpochMs")
    suspend fun pruneOlderThan(olderThanEpochMs: Long)
}
