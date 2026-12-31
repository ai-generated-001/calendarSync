package com.calendarsync.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sync_logs")
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val mappingId: Long?,
    val timestampEpochMs: Long,
    val success: Boolean,
    val summary: String,
    val errorDetail: String?,
)
