// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openbuds.protocol.catalog.JsonLite
import org.openbuds.protocol.catalog.JsonValue
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub distribution release checker: queries GitHub Releases API only when explicitly
 * triggered by the user, verifies the returned HTTPS release URL, and never downloads APKs directly.
 */
object PlatformAppUpdateChecker {
    const val isSupported: Boolean = true

    private const val REPO_WEB_PREFIX = "https://github.com/nith-in7/open-buds/"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/nith-in7/open-buds/releases/latest"
    private const val MAX_RESPONSE_BYTES = 256 * 1024

    suspend fun checkLatest(currentVersion: String): UpdateCheckState =
        withContext(Dispatchers.IO) {
            runCatching {
                val rawJson = fetchLatestReleaseJson()
                val release = parseReleaseJson(rawJson, currentVersion)
                if (release.isNewer) {
                    UpdateCheckState.Available(release)
                } else {
                    UpdateCheckState.UpToDate(currentVersion)
                }
            }.getOrElse { err ->
                UpdateCheckState.Failed(err.message ?: "Unable to check GitHub releases")
            }
        }

    internal fun parseReleaseJson(rawJson: String, currentVersion: String): AppReleaseInfo {
        val obj = JsonLite.parse(rawJson) as? JsonValue.Obj
            ?: error("Unexpected response from GitHub Releases")
        val tagName = obj.stringOrNull("tag_name")?.trim().orEmpty()
        if (tagName.isEmpty()) error("Missing release tag in GitHub response")
        val releaseName = obj.stringOrNull("name")?.trim().orEmpty().ifEmpty { tagName }
        val htmlUrl = obj.stringOrNull("html_url")?.trim().orEmpty()
        if (!htmlUrl.startsWith(REPO_WEB_PREFIX)) {
            error("Unexpected release URL returned by API")
        }
        val publishedAt = obj.stringOrNull("published_at")?.take(10).orEmpty()
        return AppReleaseInfo(
            tagName = tagName,
            releaseName = releaseName,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            isNewer = SemVer.isNewer(tagName, currentVersion),
        )
    }

    private fun fetchLatestReleaseJson(): String {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "OpenBuds-App")
        }
        try {
            val code = conn.responseCode
            if (code == 404) error("No published GitHub releases yet")
            if (code !in 200..299) error("GitHub API returned HTTP $code")
            val body = conn.inputStream?.use { input ->
                val buf = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_RESPONSE_BYTES) error("Release metadata exceeds 256 KB limit")
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }.orEmpty()
            return body
        } finally {
            conn.disconnect()
        }
    }
}
