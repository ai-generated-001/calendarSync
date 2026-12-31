package com.calendarsync.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.calendarsync.app.data.local.db.entity.SyncedEventEntity

@Dao
interface SyncedEventDao {
    @Query("SELECT * FROM synced_events WHERE mappingId = :mappingId")
    suspend fun getByMapping(mappingId: Long): List<SyncedEventEntity>

    @Query("SELECT * FROM synced_events WHERE mappingId = :mappingId AND localEventId = :localEventId LIMIT 1")
    suspend fun findByLocalId(mappingId: Long, localEventId: Long): SyncedEventEntity?

    @Query("SELECT * FROM synced_events WHERE mappingId = :mappingId AND googleEventId = :googleEventId LIMIT 1")
    suspend fun findByGoogleId(mappingId: Long, googleEventId: String): SyncedEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SyncedEventEntity): Long

    @Query("DELETE FROM synced_events WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM synced_events WHERE mappingId = :mappingId")
    suspend fun deleteByMapping(mappingId: Long)
}
