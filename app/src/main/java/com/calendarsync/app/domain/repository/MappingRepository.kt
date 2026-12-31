package com.calendarsync.app.domain.repository

import com.calendarsync.app.domain.model.CalendarMapping
import kotlinx.coroutines.flow.Flow

interface MappingRepository {
    fun observeMappings(): Flow<List<CalendarMapping>>
    suspend fun getEnabledMappings(): List<CalendarMapping>
    suspend fun upsertMapping(mapping: CalendarMapping): Long
    suspend fun deleteMapping(id: Long)
    suspend fun updateSyncState(mappingId: Long, syncToken: String?, syncedAtEpochMs: Long)
}
