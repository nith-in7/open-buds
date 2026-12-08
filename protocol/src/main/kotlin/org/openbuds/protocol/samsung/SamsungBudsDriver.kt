// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.samsung

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.BudPlacement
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
 * Pure-Kotlin Samsung Galaxy Buds RFCOMM driver (0xFD ... CRC-16/XMODEM ... 0xDD).
 * Supports Galaxy Buds+, Live, Pro, Buds2, Buds2 Pro, FE, Buds3 / 3 Pro.
 * Protocol interoperability informed by GPL-3.0 open-source research (PairFree / GalaxyBudsClient).
 */
data class SamsungFrame(val id: Int, val payload: ByteArray)

object SamsungCommands {
    const val SOM = 0xFD
    const val EOM = 0xDD

    const val MSG_EXTENDED_STATUS = 0x61
    const val MSG_STATUS_UPDATED = 0x60
    const val MSG_SET_NOISE_CONTROLS = 0x78
    const val MSG_NOISE_CONTROLS_UPDATED = 0x77
    const val MSG_EQUALIZER = 0x86
    const val MSG_GAME_MODE = 0x87
    const val MSG_FIND_MY_EARBUDS_START = 0xA0
    const val MSG_FIND_MY_EARBUDS_STOP = 0xA1

    val ALLOWED = setOf(
        MSG_SET_NOISE_CONTROLS,
        MSG_EQUALIZER,
        MSG_GAME_MODE,
        MSG_FIND_MY_EARBUDS_START,
        MSG_FIND_MY_EARBUDS_STOP,
    )
    val writeGuard = WriteGuard<Int> { it in ALLOWED }

    fun crc16(bytes: ByteArray): Int {
        var crc = 0
        for (b in bytes) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if ((crc and 0x8000) != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc
    }

    fun build(id: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        if (!writeGuard.isAllowed(id)) {
            throw SecurityException("Blocked disallowed Samsung Buds message 0x${id.toString(16)}")
        }
        val size = 1 + payload.size + 2
        val crcInput = ByteArray(1 + payload.size).apply {
            this[0] = id.toByte()
            payload.copyInto(this, 1)
        }
        val crc = crc16(crcInput)
        val out = ByteArray(3 + size + 1)
        out[0] = SOM.toByte()
        out[1] = (size and 0xFF).toByte()
        out[2] = ((size ushr 8) and 0xFF).toByte()
        crcInput.copyInto(out, 3)
        out[3 + crcInput.size] = (crc and 0xFF).toByte()
        out[3 + crcInput.size + 1] = ((crc ushr 8) and 0xFF).toByte()
        out[out.size - 1] = EOM.toByte()
        return out
    }

    const val MAX_RX_BUFFER = 4096
}

class SamsungFramer {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<SamsungFrame> {
        if (chunk.isEmpty()) return emptyList()
        buf = if (buf.size + chunk.size > SamsungCommands.MAX_RX_BUFFER) {
            chunk.takeLast(SamsungCommands.MAX_RX_BUFFER).toByteArray()
        } else {
            buf + chunk
        }
        val out = mutableListOf<SamsungFrame>()
        while (true) {
            val start = buf.indexOf(SamsungCommands.SOM.toByte())
            if (start < 0) {
                buf = ByteArray(0)
                break
            }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 3) break
            val size = ((buf[1].toInt() and 0xFF) or ((buf[2].toInt() and 0xFF) shl 8)) and 0x3FF
            val total = 3 + size + 1
            if (size < 3) {
                buf = buf.copyOfRange(1, buf.size)
                continue
            }
            if (buf.size < total) break
            val body = buf.copyOfRange(3, 3 + size)
            val crc = (body[size - 2].toInt() and 0xFF) or ((body[size - 1].toInt() and 0xFF) shl 8)
            if (buf[total - 1] == SamsungCommands.EOM.toByte() &&
                crc == SamsungCommands.crc16(body.copyOfRange(0, size - 2))
            ) {
                out += SamsungFrame(body[0].toInt() and 0xFF, body.copyOfRange(1, size - 2))
                buf = buf.copyOfRange(total, buf.size)
            } else {
                buf = buf.copyOfRange(1, buf.size)
            }
        }
        return out
    }

    companion object {
        private const val MAX_RX_BUFFER = 4096
    }
}

class SamsungBudsDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "Samsung Galaxy Buds (RFCOMM)"

    private val ioLock = Any()
    private val framer = SamsungFramer()
    private val presets = listOf(
        EqPreset(0, "Normal"),
        EqPreset(1, "Bass Boost"),
        EqPreset(2, "Soft"),
        EqPreset(3, "Dynamic"),
        EqPreset(4, "Clear"),
        EqPreset(5, "Treble Boost"),
    )

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "Samsung",
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            eqPresets = presets,
            formFactor = catalogMatch?.ui?.formFactor ?: UiFormFactor.TWS_COMPACT,
            accentHex = catalogMatch?.ui?.accentHex ?: "#1428A0",
            capabilities = DeviceCapabilities(
                hasAnc = catalogMatch?.hasFeature("anc") ?: true,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: true,
                hasLowLatency = catalogMatch?.hasFeature("low_latency") ?: true,
                hasWearDetection = false,
                hasHardwareEq = catalogMatch?.hasFeature("equalizer") ?: true,
                hasFindMyBuds = catalogMatch?.hasFeature("find_my_buds") ?: true,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = emptyList() // Buds push 0x61 Extended Status automatically on connect
    override fun onPoll(): List<ByteArray> = emptyList()

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (pkt in framer.feed(bytes)) {
            when (pkt.id) {
                SamsungCommands.MSG_EXTENDED_STATUS -> parseExtendedStatus(pkt.payload)
                SamsungCommands.MSG_STATUS_UPDATED -> parseStatusUpdate(pkt.payload)
                SamsungCommands.MSG_NOISE_CONTROLS_UPDATED -> if (pkt.payload.isNotEmpty()) {
                    applyNoiseCode(pkt.payload[0].toInt() and 0xFF)
                }
            }
        }
        _state.value != before
    }

    private fun decodePlacement(code: Int): BudPlacement = when (code) {
        1 -> BudPlacement.IN_EAR
        2 -> BudPlacement.OUT_OF_EAR
        3 -> BudPlacement.IN_OPEN_CASE
        4 -> BudPlacement.IN_CLOSED_CASE
        else -> BudPlacement.UNKNOWN
    }

    private fun toBudUnit(rawPct: Int, placement: BudPlacement): BatteryUnit {
        val pct = if (placement == BudPlacement.IN_CLOSED_CASE && rawPct == 0) {
            null
        } else {
            rawPct.takeIf { it in 0..100 }
        }
        return BatteryUnit(
            percent = pct,
            charging = placement == BudPlacement.IN_OPEN_CASE || placement == BudPlacement.IN_CLOSED_CASE,
            placement = placement,
        )
    }

    private fun parseExtendedStatus(p: ByteArray) {
        if (p.size < 8) return
        val placementByte = p[5].toInt() and 0xFF
        val leftPlacement = decodePlacement((placementByte ushr 4) and 0x0F)
        val rightPlacement = decodePlacement(placementByte and 0x0F)
        val leftUnit = toBudUnit(p[2].toInt() and 0xFF, leftPlacement)
        val rightUnit = toBudUnit(p[3].toInt() and 0xFF, rightPlacement)
        val casePct = (p[7].toInt() and 0xFF).takeIf { it in 0..100 }
        _state.update { s ->
            s.copy(
                leftWorn = if (leftPlacement != BudPlacement.UNKNOWN) leftPlacement == BudPlacement.IN_EAR else s.leftWorn,
                rightWorn = if (rightPlacement != BudPlacement.UNKNOWN) rightPlacement == BudPlacement.IN_EAR else s.rightWorn,
                battery = BatteryStatus(
                    left = leftUnit,
                    right = rightUnit,
                    case = BatteryUnit(casePct),
                ),
            )
        }
    }

    private fun parseStatusUpdate(p: ByteArray) {
        if (p.size < 6) return
        val placementByte = p[4].toInt() and 0xFF
        val leftPlacement = decodePlacement((placementByte ushr 4) and 0x0F)
        val rightPlacement = decodePlacement(placementByte and 0x0F)
        val leftUnit = toBudUnit(p[1].toInt() and 0xFF, leftPlacement)
        val rightUnit = toBudUnit(p[2].toInt() and 0xFF, rightPlacement)
        val casePct = (p[5].toInt() and 0xFF).takeIf { it in 0..100 }
        _state.update { s ->
            s.copy(
                leftWorn = if (leftPlacement != BudPlacement.UNKNOWN) leftPlacement == BudPlacement.IN_EAR else s.leftWorn,
                rightWorn = if (rightPlacement != BudPlacement.UNKNOWN) rightPlacement == BudPlacement.IN_EAR else s.rightWorn,
                battery = BatteryStatus(
                    left = leftUnit,
                    right = rightUnit,
                    case = BatteryUnit(casePct),
                ),
            )
        }
    }

    override fun onHandshakeTimeout() {
        _state.update { it.copy(capabilities = DeviceCapabilities()) }
    }

    private fun applyNoiseCode(code: Int) {
        val mode = when (code) {
            1 -> NoiseMode.ANC
            2 -> NoiseMode.TRANSPARENCY
            else -> NoiseMode.OFF
        }
        _state.update { it.copy(noiseMode = mode) }
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            val code = when (action.mode) {
                NoiseMode.OFF -> 0x00
                NoiseMode.ANC -> 0x01
                NoiseMode.TRANSPARENCY -> 0x02
            }
            _state.update { it.copy(noiseMode = action.mode) }
            listOf(SamsungCommands.build(SamsungCommands.MSG_SET_NOISE_CONTROLS, byteArrayOf(code.toByte())))
        }
        is ProtocolAction.SetEqPreset -> {
            val id = action.presetId.coerceIn(0, presets.lastIndex)
            _state.update { it.copy(activeEqPresetId = id) }
            listOf(SamsungCommands.build(SamsungCommands.MSG_EQUALIZER, byteArrayOf(id.toByte())))
        }
        is ProtocolAction.SetLowLatency -> {
            _state.update { it.copy(lowLatency = action.enabled) }
            listOf(SamsungCommands.build(SamsungCommands.MSG_GAME_MODE, byteArrayOf(if (action.enabled) 1 else 0)))
        }
        is ProtocolAction.RingEarbuds -> {
            val cmd = if (action.left || action.right) {
                SamsungCommands.MSG_FIND_MY_EARBUDS_START
            } else {
                SamsungCommands.MSG_FIND_MY_EARBUDS_STOP
            }
            listOf(SamsungCommands.build(cmd))
        }
        else -> emptyList()
    }
}
