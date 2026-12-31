package com.calendarsync.app.domain.model

data class CalendarMapping(
    val id: Long = 0,
    val accountEmail: String,
    val localCalendarId: Long,
    val localCalendarName: String,
    val googleCalendarId: String,
    val googleCalendarName: String,
    val direction: SyncDirection = SyncDirection.TWO_WAY,
    val enabled: Boolean = true,
    val googleSyncToken: String? = null,
    val lastSyncedAtEpochMs: Long? = null,
)
