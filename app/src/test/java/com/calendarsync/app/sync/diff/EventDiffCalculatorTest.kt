package com.calendarsync.app.sync.diff

import com.calendarsync.app.domain.model.CalendarEvent
import com.calendarsync.app.domain.model.ConflictPolicy
import com.calendarsync.app.domain.model.EventReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class EventDiffCalculatorTest {

    private val calculator = EventDiffCalculator()

    @Test
    fun fingerprint_normalizesTitleAndCase() {
        val a = CalendarEvent(
            title = "  Team Standup ",
            startEpochMs = 1_000L,
            endEpochMs = 2_000L,
            allDay = false,
        )
        val b = a.copy(title = "team standup", description = "Different notes")

        assertEquals(calculator.fingerprint(a), calculator.fingerprint(b))
    }

    @Test
    fun contentHash_isDeterministicRegardlessOfReminderOrder() {
        val a = CalendarEvent(
            title = "Review",
            startEpochMs = 1_000L,
            endEpochMs = 2_000L,
            reminders = listOf(EventReminder(30), EventReminder(10)),
        )
        val b = a.copy(
            reminders = listOf(EventReminder(10), EventReminder(30)),
        )
        val c = a.copy(location = "Room 42")

        assertEquals(calculator.contentHash(a), calculator.contentHash(b))
        assertNotEquals(calculator.contentHash(a), calculator.contentHash(c))
    }

    @Test
    fun resolveConflict_usesLastWriteWinsAndTieBreaker() {
        assertEquals(
            ConflictWinner.LOCAL,
            calculator.resolveConflict(200L, 100L, ConflictPolicy.LAST_WRITE_WINS_GOOGLE),
        )
        assertEquals(
            ConflictWinner.REMOTE,
            calculator.resolveConflict(100L, 200L, ConflictPolicy.LAST_WRITE_WINS_OS),
        )
        assertEquals(
            ConflictWinner.REMOTE,
            calculator.resolveConflict(100L, 100L, ConflictPolicy.LAST_WRITE_WINS_GOOGLE),
        )
        assertEquals(
            ConflictWinner.LOCAL,
            calculator.resolveConflict(100L, 100L, ConflictPolicy.LAST_WRITE_WINS_OS),
        )
    }
}
