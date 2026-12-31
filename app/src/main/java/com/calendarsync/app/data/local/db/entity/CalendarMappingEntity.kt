package com.calendarsync.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "calendar_mappings")
data class CalendarMappingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val accountEmail: String,
    val localCalendarId: Long,
    val localCalendarName: String,
    val googleCalendarId: String,
    val googleCalendarName: String,
    val direction: String,
    val enabled: Boolean,
    val googleSyncToken: String?,
    val lastSyncedAtEpochMs: Long?,
)
