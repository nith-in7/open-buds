// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

data class AppReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val htmlUrl: String,
    val publishedAt: String = "",
    val isNewer: Boolean,
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersion: String) : UpdateCheckState
    data class Available(val release: AppReleaseInfo) : UpdateCheckState
    data class Failed(val message: String) : UpdateCheckState
}

/** Semantic version comparison helper (`v0.1.0`, `0.2.1-rc1`, etc.). */
object SemVer {
    fun parseNumericParts(raw: String): List<Int>? {
        val core = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        if (core.isEmpty()) return null
        val parts = core.split('.')
        val nums = parts.map { it.toIntOrNull() ?: return null }
        return if (nums.any { it < 0 }) null else nums
    }

    fun isNewer(candidateTag: String, currentVersion: String): Boolean {
        val cand = parseNumericParts(candidateTag) ?: return false
        val curr = parseNumericParts(currentVersion) ?: return false
        val len = maxOf(cand.size, curr.size)
        for (i in 0 until len) {
            val a = cand.getOrElse(i) { 0 }
            val b = curr.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        val candPre = candidateTag.contains('-')
        val currPre = currentVersion.contains('-')
        // A stable release (no suffix) is newer than a pre-release with the same numeric version.
        return !candPre && currPre
    }
}
