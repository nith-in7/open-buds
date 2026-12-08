// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.openbuds.app.service.CallAncSettings
import org.openbuds.protocol.NoiseMode

/**
 * Lightweight persisted user preferences backed by SharedPreferences + KTX `edit {}`.
 * Survives process death for OLED theme, Call-ANC rules, and Phone-Side Pro EQ settings.
 */
class UserPreferencesStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _darkTheme = MutableStateFlow(prefs.getBoolean(KEY_DARK_THEME, true))
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _autoSelectConnected = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SELECT_CONNECTED, true))
    val autoSelectConnected: StateFlow<Boolean> = _autoSelectConnected.asStateFlow()

    private val _keepBackgroundService = MutableStateFlow(prefs.getBoolean(KEY_BACKGROUND_SERVICE, true))
    val keepBackgroundService: StateFlow<Boolean> = _keepBackgroundService.asStateFlow()

    private val _autoOpenOnConnect = MutableStateFlow(prefs.getBoolean(KEY_AUTO_OPEN_ON_CONNECT, false))
    val autoOpenOnConnect: StateFlow<Boolean> = _autoOpenOnConnect.asStateFlow()

    fun setDarkTheme(enabled: Boolean) {
        _darkTheme.value = enabled
        prefs.edit { putBoolean(KEY_DARK_THEME, enabled) }
    }

    fun setAutoSelectConnected(enabled: Boolean) {
        _autoSelectConnected.value = enabled
        prefs.edit { putBoolean(KEY_AUTO_SELECT_CONNECTED, enabled) }
    }

    fun setKeepBackgroundService(enabled: Boolean) {
        _keepBackgroundService.value = enabled
        prefs.edit { putBoolean(KEY_BACKGROUND_SERVICE, enabled) }
    }

    fun setAutoOpenOnConnect(enabled: Boolean) {
        _autoOpenOnConnect.value = enabled
        prefs.edit { putBoolean(KEY_AUTO_OPEN_ON_CONNECT, enabled) }
    }

    fun loadCallAncSettings(): CallAncSettings = CallAncSettings(
        enabled = prefs.getBoolean(KEY_CALL_ANC_ENABLED, false),
        targetModeDuringCall = runCatching {
            NoiseMode.valueOf(prefs.getString(KEY_CALL_ANC_MODE, NoiseMode.ANC.name) ?: NoiseMode.ANC.name)
        }.getOrDefault(NoiseMode.ANC),
        restorePreviousOnEnd = prefs.getBoolean(KEY_CALL_ANC_RESTORE, true),
        debounceMs = prefs.getLong(KEY_CALL_ANC_DEBOUNCE, 750L),
    )

    fun saveCallAncSettings(settings: CallAncSettings) {
        prefs.edit {
            putBoolean(KEY_CALL_ANC_ENABLED, settings.enabled)
            putString(KEY_CALL_ANC_MODE, settings.targetModeDuringCall.name)
            putBoolean(KEY_CALL_ANC_RESTORE, settings.restorePreviousOnEnd)
            putLong(KEY_CALL_ANC_DEBOUNCE, settings.debounceMs)
        }
    }

    companion object {
        private const val PREFS_NAME = "openbuds_user_prefs"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_AUTO_SELECT_CONNECTED = "auto_select_connected"
        private const val KEY_BACKGROUND_SERVICE = "keep_background_service"
        private const val KEY_AUTO_OPEN_ON_CONNECT = "auto_open_on_connect"
        private const val KEY_CALL_ANC_ENABLED = "call_anc_enabled"
        private const val KEY_CALL_ANC_MODE = "call_anc_mode"
        private const val KEY_CALL_ANC_RESTORE = "call_anc_restore"
        private const val KEY_CALL_ANC_DEBOUNCE = "call_anc_debounce_ms"
    }
}
