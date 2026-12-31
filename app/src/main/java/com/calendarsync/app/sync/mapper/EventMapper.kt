package com.calendarsync.app.sync.mapper

import com.calendarsync.app.data.remote.google.dto.GoogleEventDateTimeDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventRemindersDto
import com.calendarsync.app.data.remote.google.dto.GoogleReminderOverrideDto
import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.EventReminder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bidirectional mapper between domain CalendarEvent and Google Calendar API v3 DTOs.
 */
@Singleton
class EventMapper @Inject constructor() {

    fun toGoogleDto(event: CalendarEvent): GoogleEventDto {
        val (startDto, endDto) = if (event.allDay) {
            val startDate = Instant.ofEpochMilli(event.startEpochMs).atZone(ZoneOffset.UTC).toLocalDate()
            val endDate = Instant.ofEpochMilli(event.endEpochMs).atZone(ZoneOffset.UTC).toLocalDate()
            GoogleEventDateTimeDto(date = startDate.format(DateTimeFormatter.ISO_LOCAL_DATE)) to
                GoogleEventDateTimeDto(date = endDate.format(DateTimeFormatter.ISO_LOCAL_DATE))
        } else {
            GoogleEventDateTimeDto(
                dateTime = Instant.ofEpochMilli(event.startEpochMs).toString(),
                timeZone = event.timeZoneId,
            ) to GoogleEventDateTimeDto(
                dateTime = Instant.ofEpochMilli(event.endEpochMs).toString(),
                timeZone = event.timeZoneId,
            )
        }

        return GoogleEventDto(
            summary = event.title,
            description = event.description.ifBlank { null },
            location = event.location.ifBlank { null },
            start = startDto,
            end = endDto,
            recurrence = event.recurrenceRule?.let { listOf(it) },
            reminders = GoogleEventRemindersDto(
                useDefault = false,
                overrides = event.reminders.map {
                    GoogleReminderOverrideDto(method = it.method, minutes = it.minutesBefore)
                },
            ),
        )
    }

    fun toDomain(dto: GoogleEventDto): CalendarEvent? {
        val start = dto.start ?: return null
        val end = dto.end ?: return null
        val allDay = start.date != null

        val startMs = if (allDay) {
            LocalDate.parse(start.date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            Instant.parse(start.dateTime ?: return null).toEpochMilli()
        }

        val endMs = if (allDay) {
            LocalDate.parse(end.date ?: return null).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            Instant.parse(end.dateTime ?: return null).toEpochMilli()
        }

        return CalendarEvent(
            title = dto.summary.orEmpty(),
            description = dto.description.orEmpty(),
            location = dto.location.orEmpty(),
            startEpochMs = startMs,
            endEpochMs = endMs,
            allDay = allDay,
            timeZoneId = start.timeZone ?: "UTC",
            recurrenceRule = dto.recurrence?.firstOrNull(),
            recurringEventId = dto.recurringEventId,
            reminders = dto.reminders?.overrides?.map {
                EventReminder(minutesBefore = it.minutes, method = it.method)
            }.orEmpty(),
            updatedAtEpochMs = dto.updated?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L,
            isDeleted = dto.status == "cancelled",
            iCalUid = dto.iCalUID,
        )
    }
}
