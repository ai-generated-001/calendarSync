package com.calendarsync.app.sync.engine

import com.calendarsync.app.data.local.calendar.LocalEventRecord
import com.calendarsync.app.data.local.calendar.OsCalendarGateway
import com.calendarsync.app.data.local.db.dao.SyncedEventDao
import com.calendarsync.app.data.local.db.entity.SyncedEventEntity
import com.calendarsync.app.data.local.prefs.SyncSettingsProvider
import com.calendarsync.app.data.remote.google.GoogleCalendarGateway
import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.CalendarMapping
import com.calendarsync.app.domain.model.ConflictPolicy
import com.calendarsync.app.domain.model.SyncDirection
import com.calendarsync.app.domain.model.SyncResult
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.domain.repository.MappingRepository
import com.calendarsync.app.domain.repository.SyncLogRepository
import com.calendarsync.app.sync.diff.ConflictWinner
import com.calendarsync.app.sync.diff.EventDiffCalculator
import com.calendarsync.app.sync.mapper.EventMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates sync across enabled calendar mappings supporting:
 * - Initial fingerprint deduplication
 * - Hash-based local change detection & SHA-256 loop prevention
 * - Google syncToken incremental pulls (with HTTP 410 reset fallback)
 * - Directional sync (TWO_WAY, OS_TO_GOOGLE, GOOGLE_TO_OS)
 * - Last-write-wins conflict resolution with configurable tie-breaker
 * - Safe deletion propagation (only for tracked events still inside the sync window)
 * - Master-before-exception ordering for recurring events & single-instance cancellations
 * - Read-only dry-run preview mode
 */
@Singleton
class CalendarSyncEngine @Inject constructor(
    private val mappingRepository: MappingRepository,
    private val authRepository: AuthRepository,
    private val syncLogRepository: SyncLogRepository,
    private val osCalendarGateway: OsCalendarGateway,
    private val googleCalendarGateway: GoogleCalendarGateway,
    private val syncedEventDao: SyncedEventDao,
    private val prefsDataSource: SyncSettingsProvider,
    private val diffCalculator: EventDiffCalculator,
    private val eventMapper: EventMapper,
) {
    private val syncMutex = Mutex()

    suspend fun syncAllEnabledMappings(dryRun: Boolean = false): List<SyncResult> =
        syncMutex.withLock {
            withContext(Dispatchers.IO) {
                val mappings = mappingRepository.getEnabledMappings()
                if (mappings.isEmpty()) return@withContext emptyList()

                val accessToken = authRepository.getValidAccessToken()
                if (accessToken.isNullOrBlank()) {
                    return@withContext mappings.map { mapping ->
                        val result = SyncResult(
                            mappingId = mapping.id,
                            mappingName = "${mapping.localCalendarName} ↔ ${mapping.googleCalendarName}",
                            isDryRun = dryRun,
                            success = false,
                            errorMessage = "Not signed in to Google account",
                        )
                        if (!dryRun) {
                            syncLogRepository.record(result, "Skipped ${mapping.localCalendarName}: sign-in required")
                        }
                        result
                    }
                }

                val settings = prefsDataSource.settings.first()
                val nowMs = System.currentTimeMillis()
                val nowZoned = Instant.ofEpochMilli(nowMs).atZone(ZoneOffset.UTC)
                val windowStartMs = nowZoned.minusMonths(settings.pastWindowMonths.toLong()).toInstant().toEpochMilli()
                val windowEndMs = nowZoned.plusMonths(settings.futureWindowMonths.toLong()).toInstant().toEpochMilli()

                mappings.map { mapping ->
                    try {
                        syncMapping(
                            mapping = mapping,
                            accessToken = accessToken,
                            windowStartMs = windowStartMs,
                            windowEndMs = windowEndMs,
                            conflictPolicy = settings.conflictPolicy,
                            nowMs = nowMs,
                            dryRun = dryRun,
                        )
                    } catch (t: Throwable) {
                        val failed = SyncResult(
                            mappingId = mapping.id,
                            mappingName = "${mapping.localCalendarName} ↔ ${mapping.googleCalendarName}",
                            isDryRun = dryRun,
                            success = false,
                            errorMessage = formatThrowable(t),
                        )
                        if (!dryRun) {
                            syncLogRepository.record(failed, "Failed ${mapping.localCalendarName}: ${failed.errorMessage}")
                        }
                        failed
                    }
                }
            }
        }

    private suspend fun syncMapping(
        mapping: CalendarMapping,
        accessToken: String,
        windowStartMs: Long,
        windowEndMs: Long,
        conflictPolicy: ConflictPolicy,
        nowMs: Long,
        dryRun: Boolean,
    ): SyncResult {
        var createdLocal = 0
        var updatedLocal = 0
        var deletedLocal = 0
        var createdRemote = 0
        var updatedRemote = 0
        var deletedRemote = 0
        var linkedExisting = 0
        var conflictsResolved = 0

        val localRecords = osCalendarGateway.getEventsInWindow(
            localCalendarId = mapping.localCalendarId,
            windowStartEpochMs = windowStartMs,
            windowEndEpochMs = windowEndMs,
        )
        val localById = localRecords.associateBy { it.localEventId }

        val pullResult = googleCalendarGateway.pullEvents(
            accessToken = accessToken,
            calendarId = mapping.googleCalendarId,
            syncToken = mapping.googleSyncToken,
            windowStartEpochMs = windowStartMs,
            windowEndEpochMs = windowEndMs,
        )
        val isFullRemotePull = mapping.googleSyncToken.isNullOrBlank() || pullResult.syncTokenReset

        val remoteById = linkedMapOf<String, CalendarEvent>()
        pullResult.events.forEach { dto ->
            val id = dto.id ?: return@forEach
            val domain = eventMapper.toDomain(dto) ?: return@forEach
            remoteById[id] = domain
        }

        val trackedList = syncedEventDao.getByMapping(mapping.id)
        val trackedByLocal = trackedList.associateBy { it.localEventId }.toMutableMap()
        val trackedByRemote = trackedList.associateBy { it.googleEventId }.toMutableMap()

        val localToRemoteId = trackedList.associate { it.localEventId to it.googleEventId }.toMutableMap()
        val remoteToLocalId = trackedList.associate { it.googleEventId to it.localEventId }.toMutableMap()

        val allowPush = mapping.direction == SyncDirection.TWO_WAY || mapping.direction == SyncDirection.OS_TO_GOOGLE
        val allowPull = mapping.direction == SyncDirection.TWO_WAY || mapping.direction == SyncDirection.GOOGLE_TO_OS

        // 1. Initial deduplication: match untracked non-deleted local and remote events by fingerprint
        val untrackedLocals = localRecords
            .filter { it.localEventId !in trackedByLocal && !it.event.isDeleted }
            .sortedBy { if (it.localParentEventId == null) 0 else 1 }
        val untrackedRemoteIds = remoteById.entries
            .filter { (id, ev) ->
                id !in trackedByRemote && (
                    !ev.isDeleted ||
                        (ev.recurringEventId != null && ev.originalStartEpochMs != null)
                    )
            }
            .sortedBy { (_, ev) -> if (ev.recurringEventId == null) 0 else 1 }
            .map { it.key }

        val remoteByFingerprint = mutableMapOf<String, MutableList<String>>()
        for (remoteId in untrackedRemoteIds) {
            val ev = remoteById[remoteId] ?: continue
            if (ev.isDeleted) continue
            remoteByFingerprint.getOrPut(diffCalculator.fingerprint(ev)) { mutableListOf() }.add(remoteId)
        }

        val matchedLocalIds = mutableSetOf<Long>()
        val matchedRemoteIds = mutableSetOf<String>()

        for (localRecord in untrackedLocals) {
            val fp = diffCalculator.fingerprint(localRecord.event)
            val candidateId = remoteByFingerprint[fp]?.removeFirstOrNull() ?: continue
            val remoteEvent = remoteById[candidateId] ?: continue
            val hash = diffCalculator.contentHash(localRecord.event)
            matchedLocalIds += localRecord.localEventId
            matchedRemoteIds += candidateId
            localToRemoteId[localRecord.localEventId] = candidateId
            remoteToLocalId[candidateId] = localRecord.localEventId
            linkedExisting++

            if (!dryRun) {
                val entity = SyncedEventEntity(
                    mappingId = mapping.id,
                    localEventId = localRecord.localEventId,
                    googleEventId = candidateId,
                    iCalUid = remoteEvent.iCalUid ?: localRecord.event.iCalUid,
                    contentHash = hash,
                    lastLocalUpdatedAtEpochMs = nowMs,
                    lastRemoteUpdatedAtEpochMs = remoteEvent.updatedAtEpochMs,
                    lastSyncedAtEpochMs = nowMs,
                )
                syncedEventDao.upsert(entity)
                trackedByLocal[localRecord.localEventId] = entity
                trackedByRemote[candidateId] = entity
            }
        }

        // 2. Reconcile previously tracked events
        for (tracked in trackedList) {
            val localRecord = localById[tracked.localEventId]
            if (localRecord == null && osCalendarGateway.eventExists(tracked.localEventId)) {
                // Event still exists locally, it simply aged out of the sync window — never delete it!
                continue
            }

            val localEvent = localRecord?.event
            val localMissingOrDeleted = localEvent == null || localEvent.isDeleted
            val localHash = localEvent?.let { diffCalculator.contentHash(it) }
            val localChanged = localMissingOrDeleted || localHash != tracked.contentHash
            val localUpdatedAt = if (localChanged) nowMs else tracked.lastLocalUpdatedAtEpochMs

            val remoteEvent = remoteById[tracked.googleEventId]
            val localOutsideWindow = localEvent != null &&
                localEvent.recurrenceRule.isNullOrBlank() &&
                (localEvent.endEpochMs < windowStartMs || localEvent.startEpochMs > windowEndMs)
            val remoteDeleted = (remoteEvent != null && remoteEvent.isDeleted) ||
                (isFullRemotePull && remoteEvent == null && !localOutsideWindow)
            val remoteHash = if (remoteEvent != null && !remoteEvent.isDeleted) {
                diffCalculator.contentHash(remoteEvent)
            } else {
                null
            }
            val remoteChanged = remoteDeleted ||
                (remoteEvent != null && remoteHash != null && remoteHash != tracked.contentHash)
            val remoteUpdatedAt = when {
                remoteEvent != null && remoteEvent.updatedAtEpochMs > 0L -> remoteEvent.updatedAtEpochMs
                remoteChanged -> nowMs
                else -> tracked.lastRemoteUpdatedAtEpochMs
            }

            if (!localChanged && !remoteChanged) continue

            // Both sides deleted -> just remove tracking row
            if (localMissingOrDeleted && remoteDeleted) {
                if (!dryRun) syncedEventDao.deleteById(tracked.id)
                continue
            }

            val pushLocalToRemote = when {
                mapping.direction == SyncDirection.OS_TO_GOOGLE -> localChanged
                mapping.direction == SyncDirection.GOOGLE_TO_OS -> false
                localChanged && !remoteChanged -> true
                !localChanged && remoteChanged -> false
                else -> {
                    conflictsResolved++
                    diffCalculator.resolveConflict(localUpdatedAt, remoteUpdatedAt, conflictPolicy) == ConflictWinner.LOCAL
                }
            }

            val pullRemoteToLocal = when {
                mapping.direction == SyncDirection.GOOGLE_TO_OS -> remoteChanged
                mapping.direction == SyncDirection.OS_TO_GOOGLE -> false
                remoteChanged && !localChanged -> true
                !remoteChanged && localChanged -> false
                else -> !pushLocalToRemote
            }

            if (pushLocalToRemote && allowPush) {
                if (localMissingOrDeleted) {
                    if (!dryRun) {
                        googleCalendarGateway.deleteEvent(accessToken, mapping.googleCalendarId, tracked.googleEventId)
                        syncedEventDao.deleteById(tracked.id)
                    }
                    deletedRemote++
                } else if (localHash != null) {
                    val parentRemoteId = localRecord.localParentEventId?.let { localToRemoteId[it] }
                    if (!dryRun) {
                        val updatedDto = googleCalendarGateway.updateEvent(
                            accessToken = accessToken,
                            calendarId = mapping.googleCalendarId,
                            eventId = tracked.googleEventId,
                            event = eventMapper.toGoogleDto(localEvent, parentGoogleEventId = parentRemoteId),
                        )
                        val updatedRemoteMs = parseUpdatedEpochMs(updatedDto.updated, nowMs)
                        syncedEventDao.upsert(
                            tracked.copy(
                                contentHash = localHash,
                                lastLocalUpdatedAtEpochMs = nowMs,
                                lastRemoteUpdatedAtEpochMs = updatedRemoteMs,
                                lastSyncedAtEpochMs = nowMs,
                            ),
                        )
                    }
                    updatedRemote++
                }
            } else if (pullRemoteToLocal && allowPull) {
                if (remoteDeleted) {
                    if (!dryRun) {
                        osCalendarGateway.deleteEvent(tracked.localEventId)
                        syncedEventDao.deleteById(tracked.id)
                    }
                    deletedLocal++
                } else if (remoteEvent != null && remoteHash != null) {
                    if (!dryRun) {
                        osCalendarGateway.updateEvent(tracked.localEventId, remoteEvent)
                        syncedEventDao.upsert(
                            tracked.copy(
                                contentHash = remoteHash,
                                lastLocalUpdatedAtEpochMs = nowMs,
                                lastRemoteUpdatedAtEpochMs = remoteUpdatedAt,
                                lastSyncedAtEpochMs = nowMs,
                            ),
                        )
                    }
                    updatedLocal++
                }
            }
        }

        // 3. Push untracked local events (masters before exceptions)
        if (allowPush) {
            for (localRecord in untrackedLocals) {
                if (localRecord.localEventId in matchedLocalIds) continue
                val parentRemoteId = localRecord.localParentEventId?.let { localToRemoteId[it] }
                val isException = parentRemoteId != null && localRecord.event.originalStartEpochMs != null
                if (!dryRun) {
                    val dto = eventMapper.toGoogleDto(localRecord.event, parentGoogleEventId = parentRemoteId)
                    val savedDto = if (isException) {
                        val instanceId = googleCalendarGateway.findRecurringInstanceId(
                            accessToken = accessToken,
                            calendarId = mapping.googleCalendarId,
                            masterEventId = parentRemoteId,
                            originalStartEpochMs = localRecord.event.originalStartEpochMs,
                            allDay = localRecord.event.allDay,
                        ) ?: continue
                        googleCalendarGateway.updateEvent(
                            accessToken = accessToken,
                            calendarId = mapping.googleCalendarId,
                            eventId = instanceId,
                            event = dto,
                        )
                    } else {
                        googleCalendarGateway.createEvent(
                            accessToken = accessToken,
                            calendarId = mapping.googleCalendarId,
                            event = dto,
                        )
                    }
                    val remoteId = savedDto.id ?: continue
                    val remoteMs = parseUpdatedEpochMs(savedDto.updated, nowMs)
                    localToRemoteId[localRecord.localEventId] = remoteId
                    remoteToLocalId[remoteId] = localRecord.localEventId
                    syncedEventDao.upsert(
                        SyncedEventEntity(
                            mappingId = mapping.id,
                            localEventId = localRecord.localEventId,
                            googleEventId = remoteId,
                            iCalUid = savedDto.iCalUID ?: localRecord.event.iCalUid,
                            contentHash = diffCalculator.contentHash(localRecord.event),
                            lastLocalUpdatedAtEpochMs = nowMs,
                            lastRemoteUpdatedAtEpochMs = remoteMs,
                            lastSyncedAtEpochMs = nowMs,
                        ),
                    )
                }
                createdRemote++
            }
        }

        // 4. Pull untracked remote events (masters before exceptions, including cancelled exceptions)
        if (allowPull) {
            for (remoteId in untrackedRemoteIds) {
                if (remoteId in matchedRemoteIds) continue
                val remoteEvent = remoteById[remoteId] ?: continue
                val parentLocalId = remoteEvent.recurringEventId?.let { remoteToLocalId[it] }
                if (remoteEvent.isDeleted && parentLocalId == null) continue
                if (!dryRun) {
                    val newLocalId = osCalendarGateway.createEvent(
                        localCalendarId = mapping.localCalendarId,
                        event = remoteEvent,
                        parentLocalEventId = parentLocalId,
                    )
                    remoteToLocalId[remoteId] = newLocalId
                    localToRemoteId[newLocalId] = remoteId
                    syncedEventDao.upsert(
                        SyncedEventEntity(
                            mappingId = mapping.id,
                            localEventId = newLocalId,
                            googleEventId = remoteId,
                            iCalUid = remoteEvent.iCalUid,
                            contentHash = diffCalculator.contentHash(remoteEvent),
                            lastLocalUpdatedAtEpochMs = nowMs,
                            lastRemoteUpdatedAtEpochMs = remoteEvent.updatedAtEpochMs,
                            lastSyncedAtEpochMs = nowMs,
                        ),
                    )
                }
                createdLocal++
            }
        }

        val result = SyncResult(
            mappingId = mapping.id,
            mappingName = "${mapping.localCalendarName} ↔ ${mapping.googleCalendarName}",
            createdLocal = createdLocal,
            updatedLocal = updatedLocal,
            deletedLocal = deletedLocal,
            createdRemote = createdRemote,
            updatedRemote = updatedRemote,
            deletedRemote = deletedRemote,
            linkedExisting = linkedExisting,
            conflictsResolved = conflictsResolved,
            isDryRun = dryRun,
            success = true,
        )

        if (!dryRun) {
            val nextToken = pullResult.nextSyncToken ?: mapping.googleSyncToken
            mappingRepository.updateSyncState(
                mappingId = mapping.id,
                syncToken = nextToken,
                syncedAtEpochMs = nowMs,
            )
            syncLogRepository.record(
                result = result,
                summary = buildSummary(result),
            )
        }

        return result
    }

    private fun buildSummary(r: SyncResult): String {
        val parts = mutableListOf<String>()
        if (r.createdLocal > 0) parts += "+${r.createdLocal} OS"
        if (r.updatedLocal > 0) parts += "~${r.updatedLocal} OS"
        if (r.deletedLocal > 0) parts += "-${r.deletedLocal} OS"
        if (r.createdRemote > 0) parts += "+${r.createdRemote} Google"
        if (r.updatedRemote > 0) parts += "~${r.updatedRemote} Google"
        if (r.deletedRemote > 0) parts += "-${r.deletedRemote} Google"
        if (r.linkedExisting > 0) parts += "${r.linkedExisting} linked"
        if (r.conflictsResolved > 0) parts += "${r.conflictsResolved} conflicts"
        val details = if (parts.isEmpty()) "No changes" else parts.joinToString(", ")
        return "${r.mappingName}: $details"
    }

    private fun parseUpdatedEpochMs(raw: String?, fallbackMs: Long): Long =
        raw?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
            ?: fallbackMs

    private fun formatThrowable(t: Throwable): String {
        if (t is HttpException) {
            val code = t.code()
            val rawBody = runCatching { t.response()?.errorBody()?.string() }.getOrNull()?.trim()
            if (!rawBody.isNullOrBlank()) {
                val parsed = runCatching {
                    val errObj = Json.parseToJsonElement(rawBody).jsonObject["error"]?.jsonObject
                    val message = errObj?.get("message")?.jsonPrimitive?.contentOrNull
                    val reason = errObj?.get("errors")?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("reason")?.jsonPrimitive?.contentOrNull
                    listOfNotNull(reason, message).distinct().joinToString(" - ")
                }.getOrNull()
                val detail = parsed?.takeIf { it.isNotBlank() } ?: rawBody.take(240)
                return "HTTP $code: $detail"
            }
            return "HTTP $code ${t.message().orEmpty()}".trim()
        }
        return t.message ?: t::class.java.simpleName
    }
}
