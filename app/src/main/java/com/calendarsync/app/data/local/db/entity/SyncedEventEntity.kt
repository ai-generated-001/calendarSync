package com.calendarsync.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "synced_events",
    indices = [
        Index(value = ["mappingId"]),
        Index(value = ["mappingId", "localEventId"], unique = true),
        Index(value = ["mappingId", "googleEventId"], unique = true),
    ],
)
data class SyncedEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val mappingId: Long,
    val localEventId: Long,
    val googleEventId: String,
    val iCalUid: String?,
    val contentHash: String,
    val lastLocalUpdatedAtEpochMs: Long,
    val lastRemoteUpdatedAtEpochMs: Long,
    val lastSyncedAtEpochMs: Long,
)
