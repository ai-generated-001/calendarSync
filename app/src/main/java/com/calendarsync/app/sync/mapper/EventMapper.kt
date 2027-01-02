package com.calendarsync.app.sync.mapper

import com.calendarsync.app.data.remote.google.dto.GoogleEventDateTimeDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventRemindersDto
import com.calendarsync.app.data.remote.google.dto.GoogleReminderOverrideDto
import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.EventReminder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bidirectional mapper between domain CalendarEvent and Google Calendar API v3 DTOs.
 */
@Singleton
class EventMapper @Inject constructor() {

    fun toGoogleDto(
        event: CalendarEvent,
        parentGoogleEventId: String? = null,
    ): GoogleEventDto {
        val safeTimeZone = normalizeTimeZone(event.timeZoneId)
        val (startDto, endDto) = toDateTimePair(event.startEpochMs, event.endEpochMs, event.allDay, safeTimeZone)
        val isRecurringException = parentGoogleEventId != null && event.originalStartEpochMs != null
        val normalizedRecurrence = if (isRecurringException) {
            null
        } else {
            event.recurrenceRule
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { if (it.startsWith("RRULE:", ignoreCase = true)) it else "RRULE:$it" }
                ?.let { listOf(it) }
        }

        val originalStartDto = if (isRecurringException) {
            val origMs = event.originalStartEpochMs!!
            if (event.allDay) {
                GoogleEventDateTimeDto(
                    date = Instant.ofEpochMilli(origMs).atZone(ZoneOffset.UTC).toLocalDate()
                        .format(DateTimeFormatter.ISO_LOCAL_DATE),
                )
            } else {
                GoogleEventDateTimeDto(
                    dateTime = Instant.ofEpochMilli(origMs).toString(),
                    timeZone = safeTimeZone,
                )
            }
        } else {
            null
        }

        val validOverrides = event.reminders
            .asSequence()
            .filter { it.minutesBefore in 0..MAX_REMINDER_MINUTES }
            .map { reminder ->
                val method = if (reminder.method.equals("email", ignoreCase = true)) "email" else "popup"
                GoogleReminderOverrideDto(method = method, minutes = reminder.minutesBefore)
            }
            .distinct()
            .take(MAX_REMINDER_OVERRIDES)
            .toList()
        val hasDefaultReminder = event.reminders.any { it.minutesBefore < 0 }
        val remindersDto = if (validOverrides.isEmpty() && hasDefaultReminder) {
            GoogleEventRemindersDto(useDefault = true, overrides = null)
        } else {
            GoogleEventRemindersDto(
                useDefault = false,
                overrides = validOverrides.ifEmpty { null },
            )
        }

        return GoogleEventDto(
            summary = event.title,
            description = event.description.ifBlank { null },
            location = event.location.ifBlank { null },
            status = if (event.isDeleted) "cancelled" else null,
            start = startDto,
            end = endDto,
            recurrence = normalizedRecurrence,
            originalStartTime = originalStartDto,
            reminders = remindersDto,
        )
    }

    fun toDomain(dto: GoogleEventDto): CalendarEvent? {
        val updatedMs = dto.updated
            ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
            ?: 0L
        val originalStartMs = parseGoogleDateTime(dto.originalStartTime)?.first

        if (dto.status == "cancelled") {
            return CalendarEvent(
                title = dto.summary.orEmpty(),
                startEpochMs = originalStartMs ?: 0L,
                endEpochMs = originalStartMs ?: 0L,
                allDay = dto.originalStartTime?.date != null,
                recurringEventId = dto.recurringEventId,
                originalStartEpochMs = originalStartMs,
                updatedAtEpochMs = updatedMs,
                isDeleted = true,
                iCalUid = dto.iCalUID,
            )
        }

        val (startMs, startAllDay) = parseGoogleDateTime(dto.start) ?: return null
        val (endMs, _) = parseGoogleDateTime(dto.end) ?: return null
        val normalizedRrule = dto.recurrence
            ?.firstOrNull { it.startsWith("RRULE:", ignoreCase = true) || !it.contains(':') }
            ?.trim()
            ?.removePrefix("RRULE:")
            ?.ifBlank { null }

        return CalendarEvent(
            title = dto.summary.orEmpty(),
            description = dto.description.orEmpty(),
            location = dto.location.orEmpty(),
            startEpochMs = startMs,
            endEpochMs = endMs,
            allDay = startAllDay,
            timeZoneId = if (startAllDay) "UTC" else (dto.start?.timeZone ?: TimeZone.getDefault().id),
            recurrenceRule = normalizedRrule,
            originalStartEpochMs = originalStartMs,
            recurringEventId = dto.recurringEventId,
            reminders = dto.reminders?.overrides?.map {
                EventReminder(minutesBefore = it.minutes, method = it.method)
            }.orEmpty(),
            updatedAtEpochMs = updatedMs,
            isDeleted = false,
            iCalUid = dto.iCalUID,
        )
    }

    private fun toDateTimePair(
        startMs: Long,
        endMs: Long,
        allDay: Boolean,
        timeZoneId: String,
    ): Pair<GoogleEventDateTimeDto, GoogleEventDateTimeDto> = if (allDay) {
        val startDate = Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC).toLocalDate()
        val rawEndDate = Instant.ofEpochMilli(endMs).atZone(ZoneOffset.UTC).toLocalDate()
        val endDate = if (!rawEndDate.isAfter(startDate)) startDate.plusDays(1) else rawEndDate
        GoogleEventDateTimeDto(date = startDate.format(DateTimeFormatter.ISO_LOCAL_DATE)) to
            GoogleEventDateTimeDto(date = endDate.format(DateTimeFormatter.ISO_LOCAL_DATE))
    } else {
        val safeEndMs = endMs.coerceAtLeast(startMs)
        GoogleEventDateTimeDto(
            dateTime = Instant.ofEpochMilli(startMs).toString(),
            timeZone = timeZoneId,
        ) to GoogleEventDateTimeDto(
            dateTime = Instant.ofEpochMilli(safeEndMs).toString(),
            timeZone = timeZoneId,
        )
    }

    private fun normalizeTimeZone(rawTimeZone: String): String {
        val trimmed = rawTimeZone.trim()
        if (trimmed.isBlank()) return TimeZone.getDefault().id
        return runCatching { ZoneId.of(trimmed).id }.getOrElse { TimeZone.getDefault().id }
    }

    private fun parseGoogleDateTime(dt: GoogleEventDateTimeDto?): Pair<Long, Boolean>? {
        if (dt == null) return null
        return if (dt.date != null) {
            val ms = runCatching {
                LocalDate.parse(dt.date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull() ?: return null
            ms to true
        } else {
            val ms = runCatching {
                OffsetDateTime.parse(dt.dateTime ?: return null).toInstant().toEpochMilli()
            }.getOrNull() ?: return null
            ms to false
        }
    }

    companion object {
        private const val MAX_REMINDER_MINUTES = 40_320
        private const val MAX_REMINDER_OVERRIDES = 5
    }
}
