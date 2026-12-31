package com.calendarsync.app.data.remote.google

import com.calendarsync.app.data.remote.google.dto.GoogleCalendarListResponse
import com.calendarsync.app.data.remote.google.dto.GoogleEventDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventsListResponse
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface GoogleCalendarApi {
    @GET("users/me/calendarList")
    suspend fun listCalendars(
        @Header("Authorization") authorization: String,
        @Query("pageToken") pageToken: String? = null,
    ): GoogleCalendarListResponse

    @GET("calendars/{calendarId}/events")
    suspend fun listEvents(
        @Header("Authorization") authorization: String,
        @Path("calendarId") calendarId: String,
        @Query("syncToken") syncToken: String? = null,
        @Query("pageToken") pageToken: String? = null,
        @Query("timeMin") timeMin: String? = null,
        @Query("timeMax") timeMax: String? = null,
        @Query("showDeleted") showDeleted: Boolean = true,
        @Query("singleEvents") singleEvents: Boolean = false,
    ): GoogleEventsListResponse

    @POST("calendars/{calendarId}/events")
    suspend fun createEvent(
        @Header("Authorization") authorization: String,
        @Path("calendarId") calendarId: String,
        @Body event: GoogleEventDto,
    ): GoogleEventDto

    @PUT("calendars/{calendarId}/events/{eventId}")
    suspend fun updateEvent(
        @Header("Authorization") authorization: String,
        @Path("calendarId") calendarId: String,
        @Path("eventId") eventId: String,
        @Body event: GoogleEventDto,
    ): GoogleEventDto

    @DELETE("calendars/{calendarId}/events/{eventId}")
    suspend fun deleteEvent(
        @Header("Authorization") authorization: String,
        @Path("calendarId") calendarId: String,
        @Path("eventId") eventId: String,
    )

    @GET("calendars/{calendarId}/events/{eventId}/instances")
    suspend fun listEventInstances(
        @Header("Authorization") authorization: String,
        @Path("calendarId") calendarId: String,
        @Path("eventId") eventId: String,
        @Query("originalStart") originalStart: String,
    ): GoogleEventsListResponse
}
