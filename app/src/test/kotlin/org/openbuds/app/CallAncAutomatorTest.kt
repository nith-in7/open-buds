// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.service

import android.media.AudioManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction

@OptIn(ExperimentalCoroutinesApi::class)
class CallAncAutomatorTest {
    @Test
    fun `switches mode on call after debounce and restores previous mode on hangup`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var currentState = EarbudState(
            connected = true,
            noiseMode = NoiseMode.OFF,
            capabilities = DeviceCapabilities(hasAnc = true, hasTransparency = true),
        )
        val emitted = mutableListOf<ProtocolAction>()

        val automator = CallAncAutomator(
            audioManager = null,
            currentState = { currentState },
            sendAction = { act ->
                emitted += act
                if (act is ProtocolAction.SetNoiseMode) {
                    currentState = currentState.copy(noiseMode = act.mode)
                }
            },
            initialSettings = CallAncSettings(
                enabled = true,
                targetModeDuringCall = NoiseMode.ANC,
                restorePreviousOnEnd = true,
                debounceMs = 500L,
            ),
            dispatcher = dispatcher,
        )

        automator.handleAudioMode(AudioManager.MODE_IN_COMMUNICATION)
        advanceTimeBy(300L)
        assertTrue(emitted.isEmpty(), "Should debounce before emitting ANC switch")

        advanceTimeBy(250L)
        assertEquals(listOf(ProtocolAction.SetNoiseMode(NoiseMode.ANC)), emitted)

        automator.handleAudioMode(AudioManager.MODE_NORMAL)
        advanceTimeBy(550L)
        assertEquals(
            listOf(
                ProtocolAction.SetNoiseMode(NoiseMode.ANC),
                ProtocolAction.SetNoiseMode(NoiseMode.OFF),
            ),
            emitted,
        )
    }

    @Test
    fun `allows transparency target on transparency-only device and blocks unsupported target`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var currentState = EarbudState(
            connected = true,
            noiseMode = NoiseMode.OFF,
            capabilities = DeviceCapabilities(hasAnc = false, hasTransparency = true),
        )
        val emitted = mutableListOf<ProtocolAction>()

        val automator = CallAncAutomator(
            audioManager = null,
            currentState = { currentState },
            sendAction = { act ->
                emitted += act
                if (act is ProtocolAction.SetNoiseMode) {
                    currentState = currentState.copy(noiseMode = act.mode)
                }
            },
            initialSettings = CallAncSettings(
                enabled = true,
                targetModeDuringCall = NoiseMode.TRANSPARENCY,
                restorePreviousOnEnd = true,
                debounceMs = 200L,
            ),
            dispatcher = dispatcher,
        )

        automator.handleAudioMode(AudioManager.MODE_IN_CALL)
        advanceTimeBy(250L)
        assertEquals(listOf(ProtocolAction.SetNoiseMode(NoiseMode.TRANSPARENCY)), emitted)

        automator.handleAudioMode(AudioManager.MODE_NORMAL)
        advanceTimeBy(250L)
        assertEquals(
            listOf(
                ProtocolAction.SetNoiseMode(NoiseMode.TRANSPARENCY),
                ProtocolAction.SetNoiseMode(NoiseMode.OFF),
            ),
            emitted,
        )
    }
}
