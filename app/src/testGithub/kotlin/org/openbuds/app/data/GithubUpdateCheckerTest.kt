// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GithubUpdateCheckerTest {
    @Test
    fun `parses valid GitHub release JSON and rejects untrusted URLs`() {
        val validJson = """
            {
              "tag_name": "v0.2.0",
              "name": "OpenBuds 0.2.0",
              "html_url": "https://github.com/nith-in7/open-buds/releases/tag/v0.2.0",
              "published_at": "2026-12-10T10:00:00Z"
            }
        """.trimIndent()
        val info = PlatformAppUpdateChecker.parseReleaseJson(validJson, currentVersion = "0.1.0")
        assertEquals("v0.2.0", info.tagName)
        assertEquals("OpenBuds 0.2.0", info.releaseName)
        assertEquals("2026-12-10", info.publishedAt)
        assertTrue(info.isNewer)

        val same = PlatformAppUpdateChecker.parseReleaseJson(validJson, currentVersion = "0.2.0")
        assertFalse(same.isNewer)

        val spoofedJson = """
            {
              "tag_name": "v0.2.0",
              "html_url": "https://evil.example/fake.apk"
            }
        """.trimIndent()
        assertThrows(IllegalStateException::class.java) {
            PlatformAppUpdateChecker.parseReleaseJson(spoofedJson, currentVersion = "0.1.0")
        }
    }
}
