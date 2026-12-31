package com.calendarsync.app.domain.model

/**
 * Conflict resolution policy using last-write-wins with a configurable tie-breaker.
 */
enum class ConflictPolicy {
    LAST_WRITE_WINS_GOOGLE,
    LAST_WRITE_WINS_OS,
}
