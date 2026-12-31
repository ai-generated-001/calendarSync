package com.calendarsync.app.domain.model

data class EventReminder(
    val minutesBefore: Int,
    val method: String = "popup",
)

data class CalendarEvent(
    val title: String,
    val description: String = "",
    val location: String = "",
    val startEpochMs: Long,
    val endEpochMs: Long,
    val allDay: Boolean = false,
    val timeZoneId: String = "UTC",
    val recurrenceRule: String? = null,
    val originalStartEpochMs: Long? = null,
    val recurringEventId: String? = null,
    val reminders: List<EventReminder> = emptyList(),
    val updatedAtEpochMs: Long = 0L,
    val isDeleted: Boolean = false,
    val iCalUid: String? = null,
)
