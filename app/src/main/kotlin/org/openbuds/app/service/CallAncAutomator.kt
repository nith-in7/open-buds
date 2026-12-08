// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.service

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.openbuds.app.bluetooth.EarbudsConnectionManager
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import java.util.concurrent.Executor

data class CallAncSettings(
    val enabled: Boolean = false,
    val targetModeDuringCall: NoiseMode = NoiseMode.ANC,
    val restorePreviousOnEnd: Boolean = true,
    val debounceMs: Long = 750L,
)

/**
 * Listens to Android audio-mode transitions (MODE_IN_CALL / MODE_IN_COMMUNICATION for cellular & VoIP calls),
 * switches earbuds to ANC/Transparency after A2DP->HFP debounce, and restores the prior mode when the call ends.
 */
class CallAncAutomator(
    private val audioManager: AudioManager?,
    private val currentState: () -> EarbudState,
    private val sendAction: (ProtocolAction) -> Unit,
    initialSettings: CallAncSettings = CallAncSettings(),
    private val onSettingsPersisted: (CallAncSettings) -> Unit = {},
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    constructor(
        context: Context,
        connectionManager: EarbudsConnectionManager,
        initialSettings: CallAncSettings = CallAncSettings(),
        onSettingsPersisted: (CallAncSettings) -> Unit = {},
    ) : this(
        audioManager = context.getSystemService(AudioManager::class.java),
        currentState = { connectionManager.state.value },
        sendAction = { connectionManager.sendAction(it) },
        initialSettings = initialSettings,
        onSettingsPersisted = onSettingsPersisted,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _settings = MutableStateFlow(initialSettings)
    val settings: StateFlow<CallAncSettings> = _settings.asStateFlow()

    private val _callActive = MutableStateFlow(false)
    val callActive: StateFlow<Boolean> = _callActive.asStateFlow()

    private var previousNoiseMode: NoiseMode? = null
    private var transitionJob: Job? = null
    private var pollJob: Job? = null
    private var listenerRegistered: Boolean = false

    private val mainExecutor: Executor by lazy {
        val looper = Looper.getMainLooper()
        if (looper != null) {
            val handler = Handler(looper)
            Executor { command -> handler.post(command) }
        } else {
            Executor { command -> command.run() }
        }
    }

    private val modeListener: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AudioManager.OnModeChangedListener { mode -> handleAudioMode(mode) }
    } else {
        null
    }

    fun start() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (listenerRegistered) return
            val listener = modeListener as? AudioManager.OnModeChangedListener ?: return
            am.addOnModeChangedListener(mainExecutor, listener)
            listenerRegistered = true
        } else {
            // Legacy API 28-30 fallback: inspect current mode once and poll gently every 1.5s while app active
            pollJob?.cancel()
            pollJob = scope.launch {
                while (true) {
                    handleAudioMode(am.mode)
                    delay(1_500L)
                }
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        transitionJob?.cancel()
        transitionJob = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && listenerRegistered) {
            val listener = modeListener as? AudioManager.OnModeChangedListener
            if (listener != null) {
                runCatching { audioManager?.removeOnModeChangedListener(listener) }
            }
            listenerRegistered = false
        }
    }

    fun updateSettings(update: (CallAncSettings) -> CallAncSettings) {
        val next = update(_settings.value)
        _settings.value = next
        onSettingsPersisted(next)
    }

    fun simulateCallForTest(active: Boolean) {
        handleAudioMode(if (active) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL)
    }

    internal fun handleAudioMode(mode: Int) {
        val inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
        val wasInCall = _callActive.value
        _callActive.value = inCall

        val cfg = _settings.value
        val state = currentState()
        val supportsTarget = when (cfg.targetModeDuringCall) {
            NoiseMode.TRANSPARENCY -> state.capabilities.hasTransparency
            NoiseMode.ANC -> state.capabilities.hasAnc
            NoiseMode.OFF -> state.capabilities.hasAnc || state.capabilities.hasTransparency
        }
        if (!cfg.enabled || !state.connected || !supportsTarget) return
        if (inCall == wasInCall && (!inCall || previousNoiseMode != null)) return

        transitionJob?.cancel()
        transitionJob = scope.launch {
            if (inCall) {
                // Only capture pre-call mode once so VoIP mode-bounces never overwrite it with the call mode.
                if (previousNoiseMode == null) {
                    previousNoiseMode = state.noiseMode
                }
                delay(cfg.debounceMs) // wait for A2DP -> HFP/SCO profile switch
                if (currentState().connected) {
                    sendAction(ProtocolAction.SetNoiseMode(cfg.targetModeDuringCall))
                }
            } else if (cfg.restorePreviousOnEnd) {
                val restoreTo = previousNoiseMode ?: return@launch
                delay(cfg.debounceMs)
                previousNoiseMode = null
                if (currentState().connected) {
                    sendAction(ProtocolAction.SetNoiseMode(restoreTo))
                }
            } else {
                previousNoiseMode = null
            }
        }
    }
}
