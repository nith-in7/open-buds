// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.soundcore

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudDriver
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.EqPreset
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.WriteGuard
import org.openbuds.protocol.catalog.ModelSpec

/**
 * Pure-Kotlin Anker Soundcore RFCOMM driver (08 EE 00 00 00 / 09 FF 00 00 01 + sum8).
 * Protocol interoperability informed by GPL-3.0 open-source research (Earshot / QuickBuds).
 */
data class SoundcoreFrame(val command: Int, val body: ByteArray, val inbound: Boolean = false) {
    fun encode(): ByteArray {
        val total = body.size + 10
        val out = ByteArray(total)
        val prefix = if (inbound) IN_PREFIX else OUT_PREFIX
        prefix.copyInto(out, 0)
        out[5] = (command ushr 8).toByte()
        out[6] = (command and 0xFF).toByte()
        out[7] = (total and 0xFF).toByte()
        out[8] = ((total ushr 8) and 0xFF).toByte()
        body.copyInto(out, 9)
        out[total - 1] = checksum(out, total - 1).toByte()
        return out
    }

    companion object {
        val OUT_PREFIX = byteArrayOf(0x08, 0xEE.toByte(), 0x00, 0x00, 0x00)
        val IN_PREFIX = byteArrayOf(0x09, 0xFF.toByte(), 0x00, 0x00, 0x01)
        fun checksum(bytes: ByteArray, count: Int): Int {
            var sum = 0
            for (i in 0 until count) sum += bytes[i].toInt() and 0xFF
            return sum and 0xFF
        }
    }
}

object SoundcoreCommands {
    const val GET_STATE = 0x0101
    const val GET_INFO = 0x0105
    const val SET_EQ_PRESET = 0x0281
    const val SET_SOUND_MODES = 0x0681
    const val SET_GAME_MODE = 0x0881

    val ALLOWED = setOf(GET_STATE, GET_INFO, SET_EQ_PRESET, SET_SOUND_MODES, SET_GAME_MODE)
    val writeGuard = WriteGuard<Int> { it in ALLOWED }

    fun build(command: Int, body: ByteArray = ByteArray(0)): ByteArray {
        if (!writeGuard.isAllowed(command)) {
            throw SecurityException("Blocked disallowed Soundcore command 0x${command.toString(16)}")
        }
        return SoundcoreFrame(command, body, inbound = false).encode()
    }
}

class SoundcoreFramer {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<SoundcoreFrame> {
        if (chunk.isEmpty()) return emptyList()
        buf = if (buf.size + chunk.size > MAX_RX_BUFFER) {
            chunk.takeLast(MAX_RX_BUFFER).toByteArray()
        } else {
            buf + chunk
        }
        val out = mutableListOf<SoundcoreFrame>()
        while (buf.size >= 5) {
            val start = findStart()
            if (start < 0) {
                buf = buf.copyOfRange(maxOf(0, buf.size - 4), buf.size)
                break
            }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 9) break
            val total = (buf[7].toInt() and 0xFF) or ((buf[8].toInt() and 0xFF) shl 8)
            if (total < 10 || total > 512) {
                buf = buf.copyOfRange(1, buf.size)
                continue
            }
            if (buf.size < total) break
            val frame = buf.copyOfRange(0, total)
            if (SoundcoreFrame.checksum(frame, total - 1) != (frame[total - 1].toInt() and 0xFF)) {
                buf = buf.copyOfRange(1, buf.size)
                continue
            }
            buf = buf.copyOfRange(total, buf.size)
            val inbound = frame[0] == 0x09.toByte()
            val cmd = ((frame[5].toInt() and 0xFF) shl 8) or (frame[6].toInt() and 0xFF)
            out += SoundcoreFrame(cmd, frame.copyOfRange(9, total - 1), inbound)
        }
        return out
    }

    companion object {
        private const val MAX_RX_BUFFER = 4096
    }

    private fun findStart(): Int {
        for (i in 0..buf.size - 5) {
            val isIn = buf[i] == 0x09.toByte() && buf[i + 1] == 0xFF.toByte() && buf[i + 2] == 0.toByte() && buf[i + 3] == 0.toByte() && buf[i + 4] == 1.toByte()
            val isOut = buf[i] == 0x08.toByte() && buf[i + 1] == 0xEE.toByte() && buf[i + 2] == 0.toByte() && buf[i + 3] == 0.toByte() && buf[i + 4] == 0.toByte()
            if (isIn || isOut) return i
        }
        return -1
    }
}

class SoundcoreDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "Anker Soundcore (RFCOMM)"

    private val ioLock = Any()
    private val framer = SoundcoreFramer()
    private val presets = listOf(
        EqPreset(0, "Soundcore Signature"),
        EqPreset(1, "Acoustic"),
        EqPreset(2, "Bass Booster"),
        EqPreset(3, "Bass Reducer"),
        EqPreset(4, "Classical"),
        EqPreset(5, "Podcast"),
    )

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "Soundcore",
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            eqPresets = presets,
            formFactor = catalogMatch?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
            accentHex = catalogMatch?.ui?.accentHex ?: "#00A7E1",
            capabilities = DeviceCapabilities(
                hasAnc = catalogMatch?.hasFeature("anc") ?: true,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: true,
                hasLowLatency = catalogMatch?.hasFeature("low_latency") ?: false,
                hasHardwareEq = catalogMatch?.hasFeature("equalizer") ?: true,
                hasFindMyBuds = false,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = listOf(
        SoundcoreCommands.build(SoundcoreCommands.GET_STATE),
        SoundcoreCommands.build(SoundcoreCommands.GET_INFO),
    )

    override fun onPoll(): List<ByteArray> = listOf(
        SoundcoreCommands.build(SoundcoreCommands.GET_STATE),
    )

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (pkt in framer.feed(bytes)) {
            when (pkt.command) {
                SoundcoreCommands.GET_STATE -> parseState(pkt.body)
                SoundcoreCommands.GET_INFO -> parseInfo(pkt.body)
                SoundcoreCommands.SET_SOUND_MODES -> parseSoundModes(pkt.body)
            }
        }
        _state.value != before
    }

    private fun parseState(b: ByteArray) {
        if (b.size < 8) return
        // Common gen-1/gen-2 TWS layout: [host, tws, lBatt(0..5), rBatt(0..5), lChg, rChg, ...]
        val lRaw = b[2].toInt() and 0xFF
        val rRaw = b[3].toInt() and 0xFF
        val lPct = if (lRaw <= 5) lRaw * 20 else lRaw.takeIf { it in 0..100 }
        val rPct = if (rRaw <= 5) rRaw * 20 else rRaw.takeIf { it in 0..100 }
        val lChg = lPct != null && (b[4].toInt() and 0xFF) == 1
        val rChg = rPct != null && (b[5].toInt() and 0xFF) == 1
        _state.update { s ->
            val batt = if (s.formFactor == UiFormFactor.OVER_EAR) {
                BatteryStatus(single = BatteryUnit(lPct, lChg))
            } else {
                BatteryStatus(
                    left = BatteryUnit(lPct, lChg),
                    right = BatteryUnit(rPct, rChg),
                    case = s.battery.case,
                )
            }
            s.copy(battery = batt)
        }
    }

    private fun parseInfo(b: ByteArray) {
        if (b.size >= 5) {
            val fw = b.copyOfRange(0, minOf(b.size, 10)).decodeToString().trim('\u0000', ' ')
            if (fw.isNotBlank()) _state.update { it.copy(firmware = fw) }
        }
    }

    private fun parseSoundModes(b: ByteArray) {
        if (b.isEmpty()) return
        val mode = when (b[0].toInt() and 0xFF) {
            0 -> NoiseMode.ANC
            1 -> NoiseMode.TRANSPARENCY
            else -> NoiseMode.OFF
        }
        _state.update { it.copy(noiseMode = mode) }
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            val wire = when (action.mode) {
                NoiseMode.ANC -> 0x00
                NoiseMode.TRANSPARENCY -> 0x01
                NoiseMode.OFF -> 0x02
            }
            _state.update { it.copy(noiseMode = action.mode) }
            listOf(SoundcoreCommands.build(SoundcoreCommands.SET_SOUND_MODES, byteArrayOf(wire.toByte(), 0x00, 0x00, 0x00)))
        }
        is ProtocolAction.SetEqPreset -> {
            val id = action.presetId.coerceIn(0, presets.lastIndex)
            _state.update { it.copy(activeEqPresetId = id) }
            listOf(SoundcoreCommands.build(SoundcoreCommands.SET_EQ_PRESET, byteArrayOf(id.toByte(), 0x00)))
        }
        is ProtocolAction.SetLowLatency -> {
            _state.update { it.copy(lowLatency = action.enabled) }
            listOf(SoundcoreCommands.build(SoundcoreCommands.SET_GAME_MODE, byteArrayOf(if (action.enabled) 1 else 0)))
        }
        ProtocolAction.RefreshBattery, ProtocolAction.RefreshAll -> onPoll()
        else -> emptyList()
    }
}
