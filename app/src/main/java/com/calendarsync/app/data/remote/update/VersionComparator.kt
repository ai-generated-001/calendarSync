package com.calendarsync.app.data.remote.update

/**
 * Compares semantic-like version strings (e.g. "v0.2.0", "0.10.1", "1.0.0-beta.1").
 */
object VersionComparator {

    private data class ParsedVersion(
        val numbers: List<Int>,
        val isPreRelease: Boolean,
    )

    fun isNewer(remote: String, current: String): Boolean {
        val remoteParsed = parse(remote) ?: return false
        val currentParsed = parse(current) ?: return false

        val maxLen = maxOf(remoteParsed.numbers.size, currentParsed.numbers.size)
        for (i in 0 until maxLen) {
            val r = remoteParsed.numbers.getOrElse(i) { 0 }
            val c = currentParsed.numbers.getOrElse(i) { 0 }
            if (r != c) return r > c
        }

        // Same numeric version: stable release is considered newer than pre-release
        return !remoteParsed.isPreRelease && currentParsed.isPreRelease
    }

    fun normalize(raw: String): String = raw.trim().removePrefix("v").removePrefix("V")

    private fun parse(raw: String): ParsedVersion? {
        val stripped = normalize(raw)
        if (stripped.isBlank()) return null

        val withoutBuild = stripped.substringBefore('+')
        val core = withoutBuild.substringBefore('-')
        val isPreRelease = withoutBuild.contains('-')

        val parts = core.split('.')
        val numbers = parts.mapNotNull { it.toIntOrNull() }
        if (numbers.isEmpty() || numbers.size != parts.size) return null

        return ParsedVersion(numbers = numbers, isPreRelease = isPreRelease)
    }
}
