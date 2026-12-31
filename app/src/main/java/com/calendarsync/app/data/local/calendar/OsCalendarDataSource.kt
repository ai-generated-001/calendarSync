package com.calendarsync.app.data.local.calendar

import android.content.Context
import android.provider.CalendarContract
import com.calendarsync.app.domain.model.CalendarEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class LocalCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
)

data class LocalEventRecord(
    val localEventId: Long,
    val event: CalendarEvent,
)

/**
 * Abstraction over Android's CalendarContract ContentProvider.
 * Full CRUD and recurrence exception handling will be implemented in Milestone 2.
 */
@Singleton
class OsCalendarDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun listCalendars(): List<LocalCalendarInfo> {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
        )
        val result = mutableListOf<LocalCalendarInfo>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            null,
            null,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                result += LocalCalendarInfo(
                    id = cursor.getLong(0),
                    displayName = cursor.getString(1).orEmpty(),
                    accountName = cursor.getString(2).orEmpty(),
                    accountType = cursor.getString(3).orEmpty(),
                )
            }
        }
        return result
    }

    fun getEventsInWindow(
        localCalendarId: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<LocalEventRecord> {
        // TODO(M2): Query CalendarContract.Events and Reminders within the sync window.
        return emptyList()
    }
}
