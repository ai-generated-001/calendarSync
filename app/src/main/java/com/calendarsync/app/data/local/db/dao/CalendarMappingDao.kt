package com.calendarsync.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.calendarsync.app.data.local.db.entity.CalendarMappingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CalendarMappingDao {
    @Query("SELECT * FROM calendar_mappings ORDER BY id ASC")
    fun observeAll(): Flow<List<CalendarMappingEntity>>

    @Query("SELECT * FROM calendar_mappings WHERE enabled = 1 ORDER BY id ASC")
    suspend fun getEnabled(): List<CalendarMappingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CalendarMappingEntity): Long

    @Query("DELETE FROM calendar_mappings WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE calendar_mappings SET googleSyncToken = :syncToken, lastSyncedAtEpochMs = :syncedAtEpochMs WHERE id = :mappingId")
    suspend fun updateSyncState(mappingId: Long, syncToken: String?, syncedAtEpochMs: Long)
}
