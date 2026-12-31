package com.calendarsync.app.sync.mapper

/**
 * Minimal RFC 5545 duration parser/formatter for Android CalendarContract recurring events.
 * Supports patterns like PT1H, PT30M, P1D, P1DT2H30M, PT3600S, P2W.
 */
object IsoDurationUtils {

    private val DURATION_REGEX =
        Regex("^P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$")

    fun parseDurationMs(duration: String?): Long? {
        if (duration.isNullOrBlank()) return null
        val match = DURATION_REGEX.matchEntire(duration.trim().uppercase()) ?: return null
        val weeks = match.groupValues[1].toLongOrNull() ?: 0L
        val days = match.groupValues[2].toLongOrNull() ?: 0L
        val hours = match.groupValues[3].toLongOrNull() ?: 0L
        val minutes = match.groupValues[4].toLongOrNull() ?: 0L
        val seconds = match.groupValues[5].toLongOrNull() ?: 0L
        val totalSeconds = weeks * 7 * 86_400L +
            days * 86_400L +
            hours * 3_600L +
            minutes * 60L +
            seconds
        return if (totalSeconds > 0L) totalSeconds * 1_000L else null
    }

    fun formatDuration(durationMs: Long, allDay: Boolean): String {
        val safeMs = durationMs.coerceAtLeast(if (allDay) 86_400_000L else 60_000L)
        if (allDay) {
            val days = ((safeMs + 43_200_000L) / 86_400_000L).coerceAtLeast(1L)
            return "P${days}D"
        }
        val totalSeconds = safeMs / 1_000L
        val days = totalSeconds / 86_400L
        val hours = (totalSeconds % 86_400L) / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L

        return buildString {
            append('P')
            if (days > 0) append("${days}D")
            if (hours > 0 || minutes > 0 || seconds > 0 || days == 0L) {
                append('T')
                if (hours > 0) append("${hours}H")
                if (minutes > 0) append("${minutes}M")
                if (seconds > 0) append("${seconds}S")
                if (hours == 0L && minutes == 0L && seconds == 0L) append("0S")
            }
        }
    }
}
