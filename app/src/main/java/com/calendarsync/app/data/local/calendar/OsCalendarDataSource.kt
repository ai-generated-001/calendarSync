package com.calendarsync.app.data.local.calendar

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.EventReminder
import com.calendarsync.app.sync.mapper.IsoDurationUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

data class LocalCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val isWritable: Boolean = true,
    val isGoogleAccount: Boolean = false,
    val color: Int = 0,
)

data class LocalEventRecord(
    val localEventId: Long,
    val event: CalendarEvent,
    val localParentEventId: Long? = null,
)

interface OsCalendarGateway {
    fun listCalendars(includeGoogleAccounts: Boolean = true): List<LocalCalendarInfo>
    fun getEventsInWindow(
        localCalendarId: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<LocalEventRecord>

    fun createEvent(
        localCalendarId: Long,
        event: CalendarEvent,
        parentLocalEventId: Long? = null,
    ): Long

    fun updateEvent(localEventId: Long, event: CalendarEvent)
    fun deleteEvent(localEventId: Long)
    fun eventExists(localEventId: Long): Boolean
}

/**
 * Full abstraction over Android's CalendarContract ContentProvider supporting
 * events, reminders, all-day UTC handling, DURATION vs DTEND, RRULE masters,
 * and single-instance exceptions/cancellations.
 */
@Singleton
class OsCalendarDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : OsCalendarGateway {

    override fun listCalendars(includeGoogleAccounts: Boolean): List<LocalCalendarInfo> {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.CALENDAR_COLOR,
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
                val accessLevel = cursor.getInt(4)
                val isWritable = accessLevel >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
                if (!isWritable) continue

                val accountType = cursor.getString(3).orEmpty()
                val isGoogle = accountType.equals("com.google", ignoreCase = true)
                if (!includeGoogleAccounts && isGoogle) continue

                result += LocalCalendarInfo(
                    id = cursor.getLong(0),
                    displayName = cursor.getString(1).orEmpty().ifBlank { "Untitled Calendar" },
                    accountName = cursor.getString(2).orEmpty(),
                    accountType = accountType,
                    isWritable = true,
                    isGoogleAccount = isGoogle,
                    color = cursor.getInt(5),
                )
            }
        }
        return result.sortedWith(
            compareBy<LocalCalendarInfo> { it.isGoogleAccount }
                .thenBy { !isLocalOrColorOsAccount(it.accountType) }
                .thenBy { it.accountName.lowercase() }
                .thenBy { it.displayName.lowercase() },
        )
    }

    override fun getEventsInWindow(
        localCalendarId: Long,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): List<LocalEventRecord> {
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.EVENT_TIMEZONE,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.ORIGINAL_ID,
            CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
            CalendarContract.Events.STATUS,
            CalendarContract.Events.UID_2445,
        )

        val selection = buildString {
            append("${CalendarContract.Events.CALENDAR_ID} = ?")
            append(" AND ${CalendarContract.Events.DELETED} = 0")
            append(" AND (")
            append("(${CalendarContract.Events.DTSTART} <= ? AND (${CalendarContract.Events.DTEND} >= ? OR ${CalendarContract.Events.DTEND} IS NULL))")
            append(" OR (${CalendarContract.Events.RRULE} IS NOT NULL AND ${CalendarContract.Events.RRULE} != '')")
            append(" OR (${CalendarContract.Events.ORIGINAL_ID} IS NOT NULL)")
            append(")")
        }
        val args = arrayOf(
            localCalendarId.toString(),
            windowEndEpochMs.toString(),
            windowStartEpochMs.toString(),
        )

        val rawRecords = mutableListOf<LocalEventRecord>()
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            selection,
            args,
            "${CalendarContract.Events.DTSTART} ASC",
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val eventId = cursor.getLong(0)
                val title = cursor.getString(1).orEmpty()
                val description = cursor.getString(2).orEmpty()
                val location = cursor.getString(3).orEmpty()
                val dtStart = if (cursor.isNull(4)) continue else cursor.getLong(4)
                val allDay = cursor.getInt(7) == 1
                val dtEndRaw = if (cursor.isNull(5)) null else cursor.getLong(5)
                val durationRaw = cursor.getString(6)
                val dtEnd = when {
                    dtEndRaw != null && dtEndRaw >= dtStart -> dtEndRaw
                    else -> {
                        val parsed = IsoDurationUtils.parseDurationMs(durationRaw)
                            ?: if (allDay) 86_400_000L else 3_600_000L
                        dtStart + parsed
                    }
                }
                val timeZoneId = cursor.getString(8)?.ifBlank { null }
                    ?: if (allDay) "UTC" else TimeZone.getDefault().id
                val rrule = cursor.getString(9)?.ifBlank { null }
                val parentId = if (cursor.isNull(10)) null else cursor.getLong(10)
                val originalInstanceTime = if (cursor.isNull(11)) null else cursor.getLong(11)
                val status = cursor.getInt(12)
                val uid = cursor.getString(13)?.ifBlank { null }

                rawRecords += LocalEventRecord(
                    localEventId = eventId,
                    localParentEventId = parentId,
                    event = CalendarEvent(
                        title = title,
                        description = description,
                        location = location,
                        startEpochMs = dtStart,
                        endEpochMs = dtEnd,
                        allDay = allDay,
                        timeZoneId = if (allDay) "UTC" else timeZoneId,
                        recurrenceRule = rrule,
                        originalStartEpochMs = originalInstanceTime,
                        reminders = emptyList(),
                        isDeleted = status == CalendarContract.Events.STATUS_CANCELED,
                        iCalUid = uid,
                    ),
                )
            }
        }
        val remindersByEvent = queryRemindersForEvents(rawRecords.map { it.localEventId })
        return rawRecords.map { rec ->
            rec.copy(event = rec.event.copy(reminders = remindersByEvent[rec.localEventId].orEmpty()))
        }
    }

    override fun createEvent(
        localCalendarId: Long,
        event: CalendarEvent,
        parentLocalEventId: Long?,
    ): Long {
        val values = buildEventContentValues(event, localCalendarId, parentLocalEventId)
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to insert local calendar event: ${event.title}")
        val eventId = ContentUris.parseId(uri)
        replaceReminders(eventId, event.reminders)
        return eventId
    }

    override fun updateEvent(localEventId: Long, event: CalendarEvent) {
        val values = buildEventContentValues(event, localCalendarId = null, parentLocalEventId = null)
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId)
        context.contentResolver.update(uri, values, null, null)
        replaceReminders(localEventId, event.reminders)
    }

    override fun deleteEvent(localEventId: Long) {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId)
        context.contentResolver.delete(uri, null, null)
    }

    override fun eventExists(localEventId: Long): Boolean {
        val projection = arrayOf(CalendarContract.Events._ID)
        return context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            "${CalendarContract.Events._ID} = ? AND ${CalendarContract.Events.DELETED} = 0",
            arrayOf(localEventId.toString()),
            null,
        )?.use { it.moveToFirst() } ?: false
    }

    private fun buildEventContentValues(
        event: CalendarEvent,
        localCalendarId: Long?,
        parentLocalEventId: Long?,
    ): ContentValues = ContentValues().apply {
        if (localCalendarId != null) {
            put(CalendarContract.Events.CALENDAR_ID, localCalendarId)
        }
        put(CalendarContract.Events.TITLE, event.title)
        put(CalendarContract.Events.DESCRIPTION, event.description)
        put(CalendarContract.Events.EVENT_LOCATION, event.location)
        put(CalendarContract.Events.DTSTART, event.startEpochMs)
        put(CalendarContract.Events.ALL_DAY, if (event.allDay) 1 else 0)
        put(
            CalendarContract.Events.EVENT_TIMEZONE,
            if (event.allDay) "UTC" else event.timeZoneId.ifBlank { TimeZone.getDefault().id },
        )

        val normalizedRrule = event.recurrenceRule
            ?.trim()
            ?.removePrefix("RRULE:")
            ?.ifBlank { null }
        if (normalizedRrule != null) {
            put(CalendarContract.Events.RRULE, normalizedRrule)
            put(
                CalendarContract.Events.DURATION,
                IsoDurationUtils.formatDuration(event.endEpochMs - event.startEpochMs, event.allDay),
            )
            putNull(CalendarContract.Events.DTEND)
        } else {
            put(CalendarContract.Events.DTEND, event.endEpochMs.coerceAtLeast(event.startEpochMs))
            putNull(CalendarContract.Events.RRULE)
            putNull(CalendarContract.Events.DURATION)
        }

        if (parentLocalEventId != null && event.originalStartEpochMs != null) {
            put(CalendarContract.Events.ORIGINAL_ID, parentLocalEventId)
            put(CalendarContract.Events.ORIGINAL_INSTANCE_TIME, event.originalStartEpochMs)
            put(CalendarContract.Events.ORIGINAL_ALL_DAY, if (event.allDay) 1 else 0)
        }

        if (event.isDeleted) {
            put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CANCELED)
        }
        if (!event.iCalUid.isNullOrBlank()) {
            put(CalendarContract.Events.UID_2445, event.iCalUid)
        }
    }

    private fun queryRemindersForEvents(eventIds: List<Long>): Map<Long, List<EventReminder>> {
        if (eventIds.isEmpty()) return emptyMap()
        val projection = arrayOf(
            CalendarContract.Reminders.EVENT_ID,
            CalendarContract.Reminders.MINUTES,
            CalendarContract.Reminders.METHOD,
        )
        val result = mutableMapOf<Long, MutableList<EventReminder>>()
        eventIds.chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            context.contentResolver.query(
                CalendarContract.Reminders.CONTENT_URI,
                projection,
                "${CalendarContract.Reminders.EVENT_ID} IN ($placeholders)",
                args,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(0)
                    val minutes = cursor.getInt(1)
                    val method = when (cursor.getInt(2)) {
                        CalendarContract.Reminders.METHOD_EMAIL -> "email"
                        else -> "popup"
                    }
                    result.getOrPut(eventId) { mutableListOf() }
                        .add(EventReminder(minutesBefore = minutes, method = method))
                }
            }
        }
        return result
    }

    private fun replaceReminders(eventId: Long, reminders: List<EventReminder>) {
        context.contentResolver.delete(
            CalendarContract.Reminders.CONTENT_URI,
            "${CalendarContract.Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString()),
        )
        reminders.forEach { reminder ->
            val values = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, reminder.minutesBefore)
                put(
                    CalendarContract.Reminders.METHOD,
                    if (reminder.method.equals("email", ignoreCase = true)) {
                        CalendarContract.Reminders.METHOD_EMAIL
                    } else {
                        CalendarContract.Reminders.METHOD_ALERT
                    },
                )
            }
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, values)
        }
    }

    private fun isLocalOrColorOsAccount(accountType: String): Boolean {
        val lower = accountType.lowercase()
        return lower == "local" || lower.contains("local") ||
            lower.contains("oppo") || lower.contains("heytap") || lower.contains("oneplus")
    }
}
