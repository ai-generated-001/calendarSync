package com.calendarsync.app.data.remote.google.dto

import kotlinx.serialization.Serializable

@Serializable
data class GoogleCalendarListResponse(
    val items: List<GoogleCalendarListItemDto> = emptyList(),
    val nextPageToken: String? = null,
)

@Serializable
data class GoogleCalendarListItemDto(
    val id: String,
    val summary: String = "",
    val primary: Boolean = false,
    val timeZone: String? = null,
    val accessRole: String? = null,
)

@Serializable
data class GoogleEventsListResponse(
    val items: List<GoogleEventDto> = emptyList(),
    val nextPageToken: String? = null,
    val nextSyncToken: String? = null,
)

@Serializable
data class GoogleEventDto(
    val id: String? = null,
    val iCalUID: String? = null,
    val status: String? = null,
    val summary: String? = null,
    val description: String? = null,
    val location: String? = null,
    val updated: String? = null,
    val start: GoogleEventDateTimeDto? = null,
    val end: GoogleEventDateTimeDto? = null,
    val recurrence: List<String>? = null,
    val recurringEventId: String? = null,
    val originalStartTime: GoogleEventDateTimeDto? = null,
    val reminders: GoogleEventRemindersDto? = null,
)

@Serializable
data class GoogleEventDateTimeDto(
    val date: String? = null,
    val dateTime: String? = null,
    val timeZone: String? = null,
)

@Serializable
data class GoogleEventRemindersDto(
    val useDefault: Boolean = false,
    val overrides: List<GoogleReminderOverrideDto> = emptyList(),
)

@Serializable
data class GoogleReminderOverrideDto(
    val method: String = "popup",
    val minutes: Int = 10,
)
