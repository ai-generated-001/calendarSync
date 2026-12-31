package com.calendarsync.app.data.repository

import com.calendarsync.app.data.local.db.dao.CalendarMappingDao
import com.calendarsync.app.data.local.db.entity.CalendarMappingEntity
import com.calendarsync.app.domain.model.CalendarMapping
import com.calendarsync.app.domain.model.SyncDirection
import com.calendarsync.app.domain.repository.MappingRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MappingRepositoryImpl @Inject constructor(
    private val dao: CalendarMappingDao,
) : MappingRepository {

    override fun observeMappings(): Flow<List<CalendarMapping>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun getEnabledMappings(): List<CalendarMapping> =
        dao.getEnabled().map { it.toDomain() }

    override suspend fun upsertMapping(mapping: CalendarMapping): Long =
        dao.upsert(mapping.toEntity())

    override suspend fun deleteMapping(id: Long) = dao.deleteById(id)

    override suspend fun updateSyncState(mappingId: Long, syncToken: String?, syncedAtEpochMs: Long) {
        dao.updateSyncState(mappingId, syncToken, syncedAtEpochMs)
    }

    private fun CalendarMappingEntity.toDomain(): CalendarMapping = CalendarMapping(
        id = id,
        accountEmail = accountEmail,
        localCalendarId = localCalendarId,
        localCalendarName = localCalendarName,
        googleCalendarId = googleCalendarId,
        googleCalendarName = googleCalendarName,
        direction = SyncDirection.entries.firstOrNull { it.name == direction } ?: SyncDirection.TWO_WAY,
        enabled = enabled,
        googleSyncToken = googleSyncToken,
        lastSyncedAtEpochMs = lastSyncedAtEpochMs,
    )

    private fun CalendarMapping.toEntity(): CalendarMappingEntity = CalendarMappingEntity(
        id = id,
        accountEmail = accountEmail,
        localCalendarId = localCalendarId,
        localCalendarName = localCalendarName,
        googleCalendarId = googleCalendarId,
        googleCalendarName = googleCalendarName,
        direction = direction.name,
        enabled = enabled,
        googleSyncToken = googleSyncToken,
        lastSyncedAtEpochMs = lastSyncedAtEpochMs,
    )
}
