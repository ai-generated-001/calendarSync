package com.calendarsync.app.sync.engine

import android.content.Intent
import com.calendarsync.app.data.local.calendar.LocalCalendarInfo
import com.calendarsync.app.data.local.calendar.LocalEventRecord
import com.calendarsync.app.data.local.calendar.OsCalendarGateway
import com.calendarsync.app.data.local.db.dao.SyncedEventDao
import com.calendarsync.app.data.local.db.entity.SyncedEventEntity
import com.calendarsync.app.data.local.prefs.SyncSettings
import com.calendarsync.app.data.local.prefs.SyncSettingsProvider
import com.calendarsync.app.data.remote.google.GoogleCalendarGateway
import com.calendarsync.app.data.remote.google.RemotePullResult
import com.calendarsync.app.data.remote.google.dto.GoogleCalendarListItemDto
import com.calendarsync.app.data.remote.google.dto.GoogleEventDto
import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.CalendarMapping
import com.calendarsync.app.domain.model.ConflictPolicy
import com.calendarsync.app.domain.model.SyncDirection
import com.calendarsync.app.domain.model.SyncResult
import com.calendarsync.app.domain.repository.AuthAccountState
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.domain.repository.MappingRepository
import com.calendarsync.app.domain.repository.SyncLogEntry
import com.calendarsync.app.domain.repository.SyncLogRepository
import com.calendarsync.app.sync.diff.EventDiffCalculator
import com.calendarsync.app.sync.mapper.EventMapper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CalendarSyncEngineTest {

    private val diffCalculator = EventDiffCalculator()
    private val mapper = EventMapper()

    @Test
    fun initialSync_linksMatchingFingerprintInsteadOfDuplicating() = runTest {
        val now = Instant.parse("2027-01-10T10:00:00Z").toEpochMilli()
        val end = now + 3_600_000L
        val event = CalendarEvent(title = "Dentist", startEpochMs = now, endEpochMs = end)

        val local = FakeOsCalendarGateway(
            events = mutableMapOf(1L to LocalEventRecord(1L, event)),
        )
        val remote = FakeGoogleCalendarGateway(
            events = mutableMapOf("g1" to mapper.toGoogleDto(event).copy(id = "g1")),
        )
        val dao = FakeSyncedEventDao()
        val engine = buildEngine(
            direction = SyncDirection.TWO_WAY,
            local = local,
            remote = remote,
            dao = dao,
        )

        val results = engine.syncAllEnabledMappings(dryRun = false)
        assertEquals(1, results.size)
        assertEquals(1, results[0].linkedExisting)
        assertEquals(0, results[0].createdLocal)
        assertEquals(0, results[0].createdRemote)
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun oneWayOsToGoogle_pushesCreateUpdateAndTrackedDelete() = runTest {
        val start = Instant.parse("2027-01-12T09:00:00Z").toEpochMilli()
        val end = start + 1_800_000L
        val ev1 = CalendarEvent(title = "Standup", startEpochMs = start, endEpochMs = end)
        val local = FakeOsCalendarGateway(
            events = mutableMapOf(10L to LocalEventRecord(10L, ev1)),
        )
        val remote = FakeGoogleCalendarGateway()
        val dao = FakeSyncedEventDao()
        val engine = buildEngine(SyncDirection.OS_TO_GOOGLE, local, remote, dao)

        // Create remote
        val r1 = engine.syncAllEnabledMappings(dryRun = false).single()
        assertEquals(1, r1.createdRemote)
        assertEquals(1, remote.events.size)

        // Update remote
        local.events[10L] = LocalEventRecord(10L, ev1.copy(title = "Daily Standup"))
        val r2 = engine.syncAllEnabledMappings(dryRun = false).single()
        assertEquals(1, r2.updatedRemote)

        // Delete remote (tracked)
        local.events.clear()
        val r3 = engine.syncAllEnabledMappings(dryRun = false).single()
        assertEquals(1, r3.deletedRemote)
        assertTrue(remote.events.isEmpty())
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun twoWaySync_preventsLoopsAndResolvesConflictWithLastWriteWins() = runTest {
        val start = Instant.parse("2027-01-15T14:00:00Z").toEpochMilli()
        val end = start + 3_600_000L
        val original = CalendarEvent(title = "Planning", startEpochMs = start, endEpochMs = end)
        val local = FakeOsCalendarGateway(
            events = mutableMapOf(1L to LocalEventRecord(1L, original)),
        )
        val remote = FakeGoogleCalendarGateway()
        val dao = FakeSyncedEventDao()
        val engine = buildEngine(
            direction = SyncDirection.TWO_WAY,
            local = local,
            remote = remote,
            dao = dao,
            policy = ConflictPolicy.LAST_WRITE_WINS_GOOGLE,
        )

        // Initial push
        engine.syncAllEnabledMappings()
        // Immediate re-sync -> zero changes (loop prevention)
        val rNoop = engine.syncAllEnabledMappings().single()
        assertEquals(0, rNoop.updatedLocal)
        assertEquals(0, rNoop.updatedRemote)
        assertEquals(0, rNoop.createdLocal)
        assertEquals(0, rNoop.createdRemote)

        // Both sides edit -> remote has a newer timestamp -> remote wins
        val remoteId = remote.events.keys.single()
        local.events[1L] = LocalEventRecord(1L, original.copy(title = "Local Edit"))
        remote.events[remoteId] = mapper.toGoogleDto(original.copy(title = "Remote Edit")).copy(
            id = remoteId,
            updated = Instant.now().plusSeconds(3600).toString(),
        )
        val rConflict = engine.syncAllEnabledMappings().single()
        assertEquals(1, rConflict.conflictsResolved)
        assertEquals(1, rConflict.updatedLocal)
        assertEquals("Remote Edit", local.events[1L]?.event?.title)
    }

    @Test
    fun dryRun_reportsPlannedCountsWithoutWriting() = runTest {
        val start = Instant.parse("2027-01-20T08:00:00Z").toEpochMilli()
        val end = start + 1_800_000L
        val localEvent = CalendarEvent(title = "Local Only", startEpochMs = start, endEpochMs = end)
        val remoteEvent = CalendarEvent(title = "Remote Only", startEpochMs = start + 7_200_000L, endEpochMs = end + 7_200_000L)

        val local = FakeOsCalendarGateway(mutableMapOf(1L to LocalEventRecord(1L, localEvent)))
        val remote = FakeGoogleCalendarGateway(mutableMapOf("g9" to mapper.toGoogleDto(remoteEvent).copy(id = "g9")))
        val dao = FakeSyncedEventDao()
        val logs = FakeSyncLogRepository()
        val engine = buildEngine(SyncDirection.TWO_WAY, local, remote, dao, logs = logs)

        val preview = engine.syncAllEnabledMappings(dryRun = true).single()
        assertTrue(preview.isDryRun)
        assertEquals(1, preview.createdRemote)
        assertEquals(1, preview.createdLocal)
        assertEquals(1, local.events.size)
        assertEquals(1, remote.events.size)
        assertTrue(dao.rows.isEmpty())
        assertTrue(logs.entries.isEmpty())
    }

    @Test
    fun syncTokenReset_propagatesRemoteDeletion() = runTest {
        val start = Instant.parse("2027-01-22T09:00:00Z").toEpochMilli()
        val end = start + 1_800_000L
        val event = CalendarEvent(title = "Vanishing", startEpochMs = start, endEpochMs = end)
        val local = FakeOsCalendarGateway(mutableMapOf(1L to LocalEventRecord(1L, event)))
        val remote = FakeGoogleCalendarGateway(syncTokenResetNext = true)
        val dao = FakeSyncedEventDao().apply {
            rows += SyncedEventEntity(
                id = 1L,
                mappingId = 1L,
                localEventId = 1L,
                googleEventId = "g_old",
                iCalUid = null,
                contentHash = diffCalculator.contentHash(event),
                lastLocalUpdatedAtEpochMs = 100L,
                lastRemoteUpdatedAtEpochMs = 100L,
                lastSyncedAtEpochMs = 100L,
            )
        }
        val engine = buildEngine(
            direction = SyncDirection.GOOGLE_TO_OS,
            local = local,
            remote = remote,
            dao = dao,
            initialSyncToken = "stale_token",
        )

        val res = engine.syncAllEnabledMappings().single()
        assertEquals(1, res.deletedLocal)
        assertTrue(local.events.isEmpty())
    }

    @Test
    fun outOfWindowTrackedEvent_isNotDeleted() = runTest {
        val oldStart = Instant.parse("2020-01-01T09:00:00Z").toEpochMilli()
        val oldEnd = oldStart + 3_600_000L
        val oldEvent = CalendarEvent(title = "Old Event", startEpochMs = oldStart, endEpochMs = oldEnd)
        val local = FakeOsCalendarGateway(existingIds = mutableSetOf(1L)) // not returned in window, but still exists!
        val remote = FakeGoogleCalendarGateway(
            events = mutableMapOf("g_old" to mapper.toGoogleDto(oldEvent).copy(id = "g_old")),
        )
        val dao = FakeSyncedEventDao().apply {
            rows += SyncedEventEntity(
                id = 1L,
                mappingId = 1L,
                localEventId = 1L,
                googleEventId = "g_old",
                iCalUid = null,
                contentHash = diffCalculator.contentHash(oldEvent),
                lastLocalUpdatedAtEpochMs = 100L,
                lastRemoteUpdatedAtEpochMs = 100L,
                lastSyncedAtEpochMs = 100L,
            )
        }
        val engine = buildEngine(
            direction = SyncDirection.TWO_WAY,
            local = local,
            remote = remote,
            dao = dao,
        )

        val res = engine.syncAllEnabledMappings().single()
        assertEquals(0, res.deletedRemote)
        assertEquals(0, res.deletedLocal)
        assertTrue(remote.events.containsKey("g_old"))
        assertEquals(1, dao.rows.size)
    }

    private fun buildEngine(
        direction: SyncDirection,
        local: FakeOsCalendarGateway,
        remote: FakeGoogleCalendarGateway,
        dao: FakeSyncedEventDao,
        policy: ConflictPolicy = ConflictPolicy.LAST_WRITE_WINS_GOOGLE,
        logs: FakeSyncLogRepository = FakeSyncLogRepository(),
        initialSyncToken: String? = null,
    ): CalendarSyncEngine {
        val mappingRepo = FakeMappingRepository(
            CalendarMapping(
                id = 1L,
                accountEmail = "user@example.com",
                localCalendarId = 100L,
                localCalendarName = "Local",
                googleCalendarId = "primary",
                googleCalendarName = "Primary",
                direction = direction,
                enabled = true,
                googleSyncToken = initialSyncToken,
            ),
        )
        val authRepo = object : AuthRepository {
            override fun observeAccountState(): Flow<AuthAccountState> =
                flowOf(AuthAccountState(true, "user@example.com"))
            override fun observeAuthFlowEvent(): Flow<com.calendarsync.app.domain.repository.AuthFlowEvent?> =
                flowOf(null)
            override fun clearAuthFlowEvent() {}
            override fun resetInProgressIfIdle() {}
            override fun startAuthorizationFlow(activity: android.app.Activity, clientId: String) = error("unused")
            override suspend fun handleAuthorizationResponse(intent: Intent): Result<String?> = error("unused")
            override suspend fun getValidAccessToken(): String = "fake_token"
            override suspend fun signOut() {}
        }
        val settingsProvider = object : SyncSettingsProvider {
            override val settings: Flow<SyncSettings> = flowOf(SyncSettings(conflictPolicy = policy))
        }
        return CalendarSyncEngine(
            mappingRepository = mappingRepo,
            authRepository = authRepo,
            syncLogRepository = logs,
            osCalendarGateway = local,
            googleCalendarGateway = remote,
            syncedEventDao = dao,
            prefsDataSource = settingsProvider,
            diffCalculator = diffCalculator,
            eventMapper = mapper,
        )
    }

    private class FakeMappingRepository(initial: CalendarMapping) : MappingRepository {
        private var mapping = initial
        override fun observeMappings(): Flow<List<CalendarMapping>> = flowOf(listOf(mapping))
        override suspend fun getEnabledMappings(): List<CalendarMapping> = if (mapping.enabled) listOf(mapping) else emptyList()
        override suspend fun upsertMapping(mapping: CalendarMapping): Long {
            this.mapping = mapping
            return mapping.id
        }
        override suspend fun deleteMapping(id: Long) {}
        override suspend fun updateSyncState(mappingId: Long, syncToken: String?, syncedAtEpochMs: Long) {
            mapping = mapping.copy(googleSyncToken = syncToken, lastSyncedAtEpochMs = syncedAtEpochMs)
        }
    }

    private class FakeSyncLogRepository : SyncLogRepository {
        val entries = mutableListOf<SyncLogEntry>()
        override fun observeRecentLogs(limit: Int): Flow<List<SyncLogEntry>> = MutableStateFlow(entries.toList())
        override suspend fun record(result: SyncResult, summary: String) {
            entries += SyncLogEntry(entries.size + 1L, result.mappingId, 0L, result.success, summary, result.errorMessage)
        }
    }

    private class FakeSyncedEventDao : SyncedEventDao {
        val rows = mutableListOf<SyncedEventEntity>()
        private var nextId = 1L
        override suspend fun getByMapping(mappingId: Long): List<SyncedEventEntity> = rows.filter { it.mappingId == mappingId }
        override suspend fun findByLocalId(mappingId: Long, localEventId: Long): SyncedEventEntity? =
            rows.firstOrNull { it.mappingId == mappingId && it.localEventId == localEventId }
        override suspend fun findByGoogleId(mappingId: Long, googleEventId: String): SyncedEventEntity? =
            rows.firstOrNull { it.mappingId == mappingId && it.googleEventId == googleEventId }
        override suspend fun upsert(entity: SyncedEventEntity): Long {
            rows.removeAll { it.mappingId == entity.mappingId && it.localEventId == entity.localEventId }
            val saved = if (entity.id == 0L) entity.copy(id = nextId++) else entity
            rows += saved
            return saved.id
        }
        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }
        override suspend fun deleteByMapping(mappingId: Long) {
            rows.removeAll { it.mappingId == mappingId }
        }
    }

    private class FakeOsCalendarGateway(
        val events: MutableMap<Long, LocalEventRecord> = mutableMapOf(),
        private val existingIds: MutableSet<Long> = mutableSetOf(),
    ) : OsCalendarGateway {
        private var nextId = 100L
        override fun listCalendars(includeGoogleAccounts: Boolean): List<LocalCalendarInfo> = emptyList()
        override fun getEventsInWindow(localCalendarId: Long, windowStartEpochMs: Long, windowEndEpochMs: Long): List<LocalEventRecord> =
            events.values.toList()
        override fun createEvent(localCalendarId: Long, event: CalendarEvent, parentLocalEventId: Long?): Long {
            val id = nextId++
            events[id] = LocalEventRecord(id, event, parentLocalEventId)
            return id
        }
        override fun updateEvent(localEventId: Long, event: CalendarEvent) {
            events[localEventId] = LocalEventRecord(localEventId, event)
        }
        override fun deleteEvent(localEventId: Long) {
            events.remove(localEventId)
            existingIds.remove(localEventId)
        }
        override fun eventExists(localEventId: Long): Boolean =
            localEventId in events || localEventId in existingIds
    }

    private class FakeGoogleCalendarGateway(
        val events: MutableMap<String, GoogleEventDto> = mutableMapOf(),
        private val syncTokenResetNext: Boolean = false,
    ) : GoogleCalendarGateway {
        private var nextId = 1
        override suspend fun listCalendars(accessToken: String): List<GoogleCalendarListItemDto> = emptyList()
        override suspend fun pullEvents(
            accessToken: String,
            calendarId: String,
            syncToken: String?,
            windowStartEpochMs: Long,
            windowEndEpochMs: Long,
        ): RemotePullResult = RemotePullResult(
            events = events.values.toList(),
            nextSyncToken = "tok_${nextId}",
            syncTokenReset = syncTokenResetNext,
        )
        override suspend fun findRecurringInstanceId(
            accessToken: String,
            calendarId: String,
            masterEventId: String,
            originalStartEpochMs: Long,
            allDay: Boolean,
        ): String? = "${masterEventId}_inst_$originalStartEpochMs"
        override suspend fun createEvent(accessToken: String, calendarId: String, event: GoogleEventDto): GoogleEventDto {
            val id = "g_new_${nextId++}"
            val saved = event.copy(id = id, updated = Instant.now().toString())
            events[id] = saved
            return saved
        }
        override suspend fun updateEvent(accessToken: String, calendarId: String, eventId: String, event: GoogleEventDto): GoogleEventDto {
            val saved = event.copy(id = eventId, updated = Instant.now().toString())
            events[eventId] = saved
            return saved
        }
        override suspend fun deleteEvent(accessToken: String, calendarId: String, eventId: String) {
            events.remove(eventId)
        }
    }
}
