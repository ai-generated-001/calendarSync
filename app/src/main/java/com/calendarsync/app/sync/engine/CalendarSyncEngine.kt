package com.calendarsync.app.sync.engine

import com.calendarsync.app.data.local.calendar.OsCalendarDataSource
import com.calendarsync.app.data.local.db.dao.SyncedEventDao
import com.calendarsync.app.data.local.prefs.SyncPreferencesDataSource
import com.calendarsync.app.data.remote.google.GoogleCalendarApi
import com.calendarsync.app.domain.model.CalendarMapping
import com.calendarsync.app.domain.model.SyncResult
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.domain.repository.MappingRepository
import com.calendarsync.app.domain.repository.SyncLogRepository
import com.calendarsync.app.sync.diff.EventDiffCalculator
import com.calendarsync.app.sync.mapper.EventMapper
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates sync across enabled calendar mappings.
 * Full push/pull/conflict/recurrence logic is scheduled for Milestones 3–4.
 */
@Singleton
class CalendarSyncEngine @Inject constructor(
    private val mappingRepository: MappingRepository,
    private val authRepository: AuthRepository,
    private val syncLogRepository: SyncLogRepository,
    private val osCalendarDataSource: OsCalendarDataSource,
    private val googleCalendarApi: GoogleCalendarApi,
    private val syncedEventDao: SyncedEventDao,
    private val prefsDataSource: SyncPreferencesDataSource,
    private val diffCalculator: EventDiffCalculator,
    private val eventMapper: EventMapper,
) {
    suspend fun syncAllEnabledMappings(): List<SyncResult> {
        val mappings = mappingRepository.getEnabledMappings()
        if (mappings.isEmpty()) return emptyList()

        val accessToken = authRepository.getValidAccessToken()
        if (accessToken.isNullOrBlank()) {
            return mappings.map { mapping ->
                val result = SyncResult(
                    mappingId = mapping.id,
                    success = false,
                    errorMessage = "Not signed in to Google account",
                )
                syncLogRepository.record(result, "Skipped ${mapping.localCalendarName}: sign-in required")
                result
            }
        }

        val settings = prefsDataSource.settings.first()
        return mappings.map { mapping -> syncMapping(mapping, accessToken, settings.pastWindowMonths, settings.futureWindowMonths) }
    }

    private suspend fun syncMapping(
        mapping: CalendarMapping,
        accessToken: String,
        pastWindowMonths: Int,
        futureWindowMonths: Int,
    ): SyncResult {
        // TODO(M3/M4): Implement directional sync, fingerprint matching, syncToken pull,
        // last-write-wins conflict resolution, recurrence handling, and safe deletion propagation.
        val result = SyncResult(mappingId = mapping.id, success = true)
        syncLogRepository.record(result, "Scaffold sync run for ${mapping.localCalendarName} <-> ${mapping.googleCalendarName}")
        return result
    }
}
