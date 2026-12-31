package com.calendarsync.app.sync.diff

import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.ConflictPolicy
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

enum class ConflictWinner {
    LOCAL,
    REMOTE,
}

/**
 * Computes deterministic fingerprints for initial-sync deduplication,
 * SHA-256 content hashes for loop prevention, and last-write-wins conflict resolution.
 */
@Singleton
class EventDiffCalculator @Inject constructor() {

    fun fingerprint(event: CalendarEvent): String {
        val normalizedTitle = event.title.trim().lowercase()
        return "$normalizedTitle|${event.startEpochMs}|${event.endEpochMs}|${event.allDay}"
    }

    fun contentHash(event: CalendarEvent): String {
        val remindersCanonical = event.reminders
            .sortedWith(compareBy({ it.minutesBefore }, { it.method }))
            .joinToString(",") { "${it.method}:${it.minutesBefore}" }

        val payload = buildString {
            append(event.title.trim()).append('\n')
            append(event.description.trim()).append('\n')
            append(event.location.trim()).append('\n')
            append(event.startEpochMs).append('\n')
            append(event.endEpochMs).append('\n')
            append(event.allDay).append('\n')
            if (event.recurrenceRule != null) {
                append(event.timeZoneId).append('\n')
            }
            append(event.recurrenceRule.orEmpty()).append('\n')
            append(event.originalStartEpochMs ?: -1L).append('\n')
            append(remindersCanonical)
        }

        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun resolveConflict(
        localUpdatedAtEpochMs: Long,
        remoteUpdatedAtEpochMs: Long,
        policy: ConflictPolicy,
    ): ConflictWinner = when {
        localUpdatedAtEpochMs > remoteUpdatedAtEpochMs -> ConflictWinner.LOCAL
        remoteUpdatedAtEpochMs > localUpdatedAtEpochMs -> ConflictWinner.REMOTE
        policy == ConflictPolicy.LAST_WRITE_WINS_OS -> ConflictWinner.LOCAL
        else -> ConflictWinner.REMOTE
    }
}
