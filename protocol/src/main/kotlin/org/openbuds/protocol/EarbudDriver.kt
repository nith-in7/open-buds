// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import kotlinx.coroutines.flow.StateFlow

/** High-level user or automation action translated by an explicit [EarbudDriver]. */
sealed interface ProtocolAction {
    data class SetNoiseMode(
        val mode: NoiseMode,
        val subMode: AncSubMode? = null,
        val level: Int? = null,
    ) : ProtocolAction

    data class SetLowLatency(val enabled: Boolean) : ProtocolAction
    data class SetWearDetection(val enabled: Boolean) : ProtocolAction
    data class SetSpatialAudio(val enabled: Boolean) : ProtocolAction
    data class SetSpatialHeadTracking(val enabled: Boolean) : ProtocolAction
    data class SetTouchMapping(val gesture: TouchGesture, val action: TouchAction) : ProtocolAction
    data class SetEqPreset(val presetId: Int) : ProtocolAction
    data class SetCustomEq(val gainsDb: List<Float>) : ProtocolAction
    data class SetBassWave(val enabled: Boolean? = null, val level: Int? = null) : ProtocolAction
    data class SetDualConnection(val enabled: Boolean) : ProtocolAction
    data class RingEarbuds(val left: Boolean, val right: Boolean) : ProtocolAction
    data object RefreshBattery : ProtocolAction
    data object RefreshAll : ProtocolAction
}

/**
 * Safety gate ensuring a driver only emits explicitly allow-listed control frames
 * and never sends OTA/DFU, factory reset, or debug memory commands.
 */
fun interface WriteGuard<T> {
    fun isAllowed(packet: T): Boolean
}

/**
 * Contract for an explicitly supported vendor protocol driver (pure Kotlin, no Android imports).
 */
interface EarbudDriver {
    val driverName: String
    val state: StateFlow<EarbudState>

    /** Initial handshake / capability / state read packets sent right after RFCOMM/GATT opens. */
    fun onConnect(): List<ByteArray>

    /** Periodic keep-alive or battery poll packets. */
    fun onPoll(): List<ByteArray>

    /** Feeds raw incoming bytes from the socket; returns true if [state] changed. */
    fun onBytesReceived(bytes: ByteArray): Boolean

    /** Optional queued follow-up frames produced asynchronously inside [onBytesReceived] (e.g. multi-step key exchange). */
    fun drainPendingTx(): List<ByteArray> = emptyList()

    /** Encodes an allowed [ProtocolAction] into wire frames (passing through WriteGuard). */
    fun buildCommand(action: ProtocolAction): List<ByteArray>

    /** Optional read-back frames sent ~300-1000ms after a write to verify earbuds applied it. */
    fun buildReadBack(action: ProtocolAction): List<ByteArray> = emptyList()

    /** Called if the socket opened cleanly but no vendor RX bytes arrived within handshake timeout. */
    fun onHandshakeTimeout() {}
}
