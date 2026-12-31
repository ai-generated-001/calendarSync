package com.calendarsync.app.data.remote.google

import com.calendarsync.app.data.remote.google.dto.GoogleCalendarListItemDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventDto
import retrofit2.HttpException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

data class RemotePullResult(
    val events: List<GoogleEventDto>,
    val nextSyncToken: String?,
    val syncTokenReset: Boolean = false,
)

interface GoogleCalendarGateway {
    suspend fun listCalendars(accessToken: String): List<GoogleCalendarListItemDto>
    suspend fun pullEvents(
        accessToken: String,
        calendarId: String,
        syncToken: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): RemotePullResult

    suspend fun findRecurringInstanceId(
        accessToken: String,
        calendarId: String,
        masterEventId: String,
        originalStartEpochMs: Long,
        allDay: Boolean,
    ): String?

    suspend fun createEvent(
        accessToken: String,
        calendarId: String,
        event: GoogleEventDto,
    ): GoogleEventDto

    suspend fun updateEvent(
        accessToken: String,
        calendarId: String,
        eventId: String,
        event: GoogleEventDto,
    ): GoogleEventDto

    suspend fun deleteEvent(
        accessToken: String,
        calendarId: String,
        eventId: String,
    )
}

@Singleton
class GoogleCalendarGatewayImpl @Inject constructor(
    private val api: GoogleCalendarApi,
) : GoogleCalendarGateway {

    override suspend fun listCalendars(accessToken: String): List<GoogleCalendarListItemDto> {
        val auth = "Bearer $accessToken"
        val items = mutableListOf<GoogleCalendarListItemDto>()
        var pageToken: String? = null
        do {
            val response = api.listCalendars(authorization = auth, pageToken = pageToken)
            items += response.items
            pageToken = response.nextPageToken
        } while (!pageToken.isNullOrBlank())
        return items
    }

    override suspend fun pullEvents(
        accessToken: String,
        calendarId: String,
        syncToken: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
    ): RemotePullResult {
        return try {
            fetchAllPages(
                accessToken = accessToken,
                calendarId = calendarId,
                syncToken = syncToken,
                windowStartEpochMs = windowStartEpochMs,
                windowEndEpochMs = windowEndEpochMs,
                syncTokenReset = false,
            )
        } catch (e: HttpException) {
            if (e.code() == 410 && !syncToken.isNullOrBlank()) {
                // Google syncToken expired: fall back to full windowed pull.
                fetchAllPages(
                    accessToken = accessToken,
                    calendarId = calendarId,
                    syncToken = null,
                    windowStartEpochMs = windowStartEpochMs,
                    windowEndEpochMs = windowEndEpochMs,
                    syncTokenReset = true,
                )
            } else {
                throw e
            }
        }
    }

    override suspend fun findRecurringInstanceId(
        accessToken: String,
        calendarId: String,
        masterEventId: String,
        originalStartEpochMs: Long,
        allDay: Boolean,
    ): String? {
        val originalStart = if (allDay) {
            Instant.ofEpochMilli(originalStartEpochMs)
                .atZone(ZoneOffset.UTC)
                .toLocalDate()
                .format(DateTimeFormatter.ISO_LOCAL_DATE)
        } else {
            Instant.ofEpochMilli(originalStartEpochMs).toString()
        }
        val response = api.listEventInstances(
            authorization = "Bearer $accessToken",
            calendarId = calendarId,
            eventId = masterEventId,
            originalStart = originalStart,
        )
        return response.items.firstOrNull()?.id
    }

    private suspend fun fetchAllPages(
        accessToken: String,
        calendarId: String,
        syncToken: String?,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        syncTokenReset: Boolean,
    ): RemotePullResult {
        val auth = "Bearer $accessToken"
        val events = mutableListOf<GoogleEventDto>()
        var pageToken: String? = null
        var nextSyncToken: String? = null
        val useIncremental = !syncToken.isNullOrBlank()
        val timeMin = if (useIncremental) null else Instant.ofEpochMilli(windowStartEpochMs).toString()
        val timeMax = if (useIncremental) null else Instant.ofEpochMilli(windowEndEpochMs).toString()

        do {
            val response = api.listEvents(
                authorization = auth,
                calendarId = calendarId,
                syncToken = if (useIncremental) syncToken else null,
                pageToken = pageToken,
                timeMin = timeMin,
                timeMax = timeMax,
                showDeleted = true,
                singleEvents = false,
            )
            events += response.items
            pageToken = response.nextPageToken
            if (!response.nextSyncToken.isNullOrBlank()) {
                nextSyncToken = response.nextSyncToken
            }
        } while (!pageToken.isNullOrBlank())

        return RemotePullResult(
            events = events,
            nextSyncToken = nextSyncToken,
            syncTokenReset = syncTokenReset,
        )
    }

    override suspend fun createEvent(
        accessToken: String,
        calendarId: String,
        event: GoogleEventDto,
    ): GoogleEventDto = api.createEvent("Bearer $accessToken", calendarId, event)

    override suspend fun updateEvent(
        accessToken: String,
        calendarId: String,
        eventId: String,
        event: GoogleEventDto,
    ): GoogleEventDto = api.updateEvent("Bearer $accessToken", calendarId, eventId, event)

    override suspend fun deleteEvent(
        accessToken: String,
        calendarId: String,
        eventId: String,
    ) {
        api.deleteEvent("Bearer $accessToken", calendarId, eventId)
    }
}
