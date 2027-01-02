package com.calendarsync.app.sync.mapper

import com.calendarsync.app.data.remote.google.dto.GoogleEventDateTimeDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventDto
import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.EventReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class EventMapperTest {

    private val mapper = EventMapper()

    @Test
    fun toGoogleDto_normalizesRrulePrefixAndReminders() {
        val start = Instant.parse("2026-12-31T10:00:00Z").toEpochMilli()
        val end = Instant.parse("2026-12-31T11:00:00Z").toEpochMilli()
        val event = CalendarEvent(
            title = "Weekly Sync",
            description = "Status",
            location = "Room A",
            startEpochMs = start,
            endEpochMs = end,
            allDay = false,
            timeZoneId = "America/Los_Angeles",
            recurrenceRule = "FREQ=WEEKLY;BYDAY=TH",
            reminders = listOf(EventReminder(15, "popup")),
        )

        val dto = mapper.toGoogleDto(event)
        assertEquals(listOf("RRULE:FREQ=WEEKLY;BYDAY=TH"), dto.recurrence)
        assertEquals("America/Los_Angeles", dto.start?.timeZone)
        assertEquals(15, dto.reminders?.overrides?.firstOrNull()?.minutes)
        assertNull(dto.status)
    }

    @Test
    fun toDomain_allDayEventUsesUtcDates() {
        val dto = GoogleEventDto(
            id = "g1",
            summary = "Holiday",
            start = GoogleEventDateTimeDto(date = "2027-01-01"),
            end = GoogleEventDateTimeDto(date = "2027-01-02"),
            recurrence = listOf("RRULE:FREQ=YEARLY"),
        )

        val domain = mapper.toDomain(dto)
        assertNotNull(domain)
        assertTrue(domain!!.allDay)
        assertEquals("UTC", domain.timeZoneId)
        assertEquals(
            LocalDate.of(2027, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            domain.startEpochMs,
        )
        assertEquals("FREQ=YEARLY", domain.recurrenceRule)
        assertFalse(domain.isDeleted)
    }

    @Test
    fun toDomain_cancelledExceptionReturnsTombstone() {
        val orig = "2027-01-07T10:00:00Z"
        val dto = GoogleEventDto(
            id = "g1_exc",
            status = "cancelled",
            recurringEventId = "g1",
            originalStartTime = GoogleEventDateTimeDto(dateTime = orig),
            updated = "2026-12-31T12:00:00Z",
        )

        val domain = mapper.toDomain(dto)
        assertNotNull(domain)
        assertTrue(domain!!.isDeleted)
        assertEquals("g1", domain.recurringEventId)
        assertEquals(Instant.parse(orig).toEpochMilli(), domain.originalStartEpochMs)
    }

    @Test
    fun isoDurationUtils_roundTrips() {
        assertEquals(3_600_000L, IsoDurationUtils.parseDurationMs("PT1H"))
        assertEquals(90_000_000L, IsoDurationUtils.parseDurationMs("P1DT1H"))
        assertEquals("P1D", IsoDurationUtils.formatDuration(86_400_000L, allDay = true))
        assertEquals("PT1H30M", IsoDurationUtils.formatDuration(5_400_000L, allDay = false))
    }

    @Test
    fun toDomain_parsesNonUtcRfc3339Offsets() {
        val dto = GoogleEventDto(
            id = "g_offset",
            summary = "Beijing Meeting",
            start = GoogleEventDateTimeDto(dateTime = "2027-01-10T09:00:00+08:00"),
            end = GoogleEventDateTimeDto(dateTime = "2027-01-10T10:30:00+08:00"),
            updated = "2027-01-09T12:00:00-08:00",
        )

        val domain = mapper.toDomain(dto)
        assertNotNull(domain)
        assertEquals(Instant.parse("2027-01-10T01:00:00Z").toEpochMilli(), domain!!.startEpochMs)
        assertEquals(Instant.parse("2027-01-10T02:30:00Z").toEpochMilli(), domain.endEpochMs)
        assertEquals(Instant.parse("2027-01-09T20:00:00Z").toEpochMilli(), domain.updatedAtEpochMs)
    }

    @Test
    fun toGoogleDto_allDaySameStartAndEndBecomesNextDay() {
        val day = LocalDate.of(2027, 2, 14).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val event = CalendarEvent(
            title = "All Day",
            startEpochMs = day,
            endEpochMs = day,
            allDay = true,
            timeZoneId = "UTC",
        )

        val dto = mapper.toGoogleDto(event)
        assertEquals("2027-02-14", dto.start?.date)
        assertEquals("2027-02-15", dto.end?.date)
    }

    @Test
    fun toGoogleDto_encodesDefaultReminderFieldsWithEncodeDefaultsFalse() {
        val json = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
            explicitNulls = false
        }
        val start = Instant.parse("2027-01-05T10:00:00Z").toEpochMilli()
        val end = Instant.parse("2027-01-05T11:00:00Z").toEpochMilli()
        val event = CalendarEvent(
            title = "Standup",
            startEpochMs = start,
            endEpochMs = end,
            allDay = false,
            timeZoneId = "UTC",
            reminders = listOf(EventReminder(10, "popup")),
        )

        val dto = mapper.toGoogleDto(event)
        val encoded = json.encodeToString(GoogleEventDto.serializer(), dto)
        assertTrue("Expected useDefault in JSON: $encoded", encoded.contains("\"useDefault\":false"))
        assertTrue("Expected method in JSON: $encoded", encoded.contains("\"method\":\"popup\""))
        assertTrue("Expected minutes in JSON: $encoded", encoded.contains("\"minutes\":10"))
    }

    @Test
    fun toGoogleDto_sanitizesDefaultAndOutOfRangeReminders() {
        val start = Instant.parse("2027-01-05T10:00:00Z").toEpochMilli()
        val end = Instant.parse("2027-01-05T11:00:00Z").toEpochMilli()

        val defaultOnlyEvent = CalendarEvent(
            title = "Default Reminder",
            startEpochMs = start,
            endEpochMs = end,
            allDay = false,
            timeZoneId = "UTC",
            reminders = listOf(EventReminder(-1, "popup")),
        )
        val defaultDto = mapper.toGoogleDto(defaultOnlyEvent)
        assertTrue(defaultDto.reminders!!.useDefault)
        assertNull(defaultDto.reminders!!.overrides)

        val noisyEvent = CalendarEvent(
            title = "Noisy Reminders",
            startEpochMs = start,
            endEpochMs = end,
            allDay = false,
            timeZoneId = "UTC",
            reminders = listOf(
                EventReminder(5, "popup"),
                EventReminder(5, "popup"),
                EventReminder(10, "email"),
                EventReminder(15, "popup"),
                EventReminder(30, "popup"),
                EventReminder(60, "popup"),
                EventReminder(120, "popup"),
                EventReminder(50_000, "popup"),
            ),
        )
        val noisyDto = mapper.toGoogleDto(noisyEvent)
        assertFalse(noisyDto.reminders!!.useDefault)
        assertEquals(5, noisyDto.reminders!!.overrides?.size)
        assertNull(noisyDto.recurringEventId)
    }
}
