// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

/**
 * Play Store distribution stub: keeps zero network code and zero INTERNET permission.
 */
object PlatformAppUpdateChecker {
    const val isSupported: Boolean = false

    suspend fun checkLatest(currentVersion: String): UpdateCheckState =
        UpdateCheckState.UpToDate(currentVersion)
}
