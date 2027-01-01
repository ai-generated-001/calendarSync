package com.calendarsync.app.data.remote.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun isNewer_comparesNumericComponents() {
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.1.0"))
        assertTrue(VersionComparator.isNewer("v0.10.0", "v0.9.0"))
        assertTrue(VersionComparator.isNewer("1.0.0", "0.99.99"))
        assertTrue(VersionComparator.isNewer("v1.2.1", "1.2"))
        assertFalse(VersionComparator.isNewer("v0.1.0", "0.1.0"))
        assertFalse(VersionComparator.isNewer("0.1.0", "v0.2.0"))
        assertFalse(VersionComparator.isNewer("v1.2", "1.2.0"))
    }

    @Test
    fun isNewer_treatsStableAsNewerThanPreRelease() {
        assertTrue(VersionComparator.isNewer("v1.0.0", "1.0.0-beta.1"))
        assertFalse(VersionComparator.isNewer("v1.0.0-beta.1", "1.0.0"))
    }

    @Test
    fun isNewer_handlesInvalidStringsSafely() {
        assertFalse(VersionComparator.isNewer("nightly", "0.1.0"))
        assertFalse(VersionComparator.isNewer("v0.2.0", ""))
    }

    @Test
    fun gitHubReleaseDto_deserializesSnakeCaseFields() {
        val json = Json { ignoreUnknownKeys = true }
        val payload = """
            {
              "tag_name": "v0.2.0",
              "name": "Release 0.2.0",
              "body": "Bug fixes and auto-updater",
              "html_url": "https://github.com/ai-generated-001/calendarSync/releases/tag/v0.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "CalendarSync-v0.2.0.apk",
                  "browser_download_url": "https://github.com/ai-generated-001/calendarSync/releases/download/v0.2.0/CalendarSync-v0.2.0.apk",
                  "size": 4300000,
                  "content_type": "application/vnd.android.package-archive"
                }
              ]
            }
        """.trimIndent()

        val release = json.decodeFromString<GitHubReleaseDto>(payload)
        assertEquals("v0.2.0", release.tagName)
        assertEquals("Bug fixes and auto-updater", release.body)
        assertEquals(1, release.assets.size)
        assertEquals("CalendarSync-v0.2.0.apk", release.assets[0].name)
        assertEquals(4300000L, release.assets[0].size)
        assertEquals(
            "https://github.com/ai-generated-001/calendarSync/releases/download/v0.2.0/CalendarSync-v0.2.0.apk",
            release.assets[0].browserDownloadUrl,
        )
    }
}
