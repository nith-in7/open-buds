// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.bose

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudDriver
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.WriteGuard
import org.openbuds.protocol.catalog.ModelSpec

/**
 * Pure-Kotlin Bose BMAP RFCOMM driver for QC35 / QC45 / NC700 / QC Ultra headphones & earbuds.
 * Framing: [block, function, flags=(dev<<6)|(port<<4)|op, payloadLen, payload...].
 * Protocol interoperability informed by GPL-3.0 open-source research (Earshot / bosectl).
 */
data class BmapFrame(val block: Int, val function: Int, val operator: Int, val payload: ByteArray) {
    fun encode(): ByteArray {
        val out = ByteArray(4 + payload.size)
        out[0] = block.toByte()
        out[1] = function.toByte()
        out[2] = (operator and 0x0F).toByte()
        out[3] = payload.size.toByte()
        payload.copyInto(out, 4)
        return out
    }
}

object BoseCommands {
    const val OP_GET = 1
    const val OP_SET_GET = 2
    const val OP_STATUS = 3

    const val BLK_INFO = 0
    const val FN_BMAP_VER = 1
    const val FN_FIRMWARE = 5

    const val BLK_SETTINGS = 1
    const val FN_ANC_LEVEL = 6

    const val BLK_STATUS = 2
    const val FN_BATTERY = 2

    val ALLOWED_PAIRS = setOf(
        BLK_INFO to FN_BMAP_VER,
        BLK_INFO to FN_FIRMWARE,
        BLK_SETTINGS to FN_ANC_LEVEL,
        BLK_STATUS to FN_BATTERY,
    )
    val writeGuard = WriteGuard<Pair<Int, Int>> { it in ALLOWED_PAIRS }

    fun build(block: Int, function: Int, op: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        if (!writeGuard.isAllowed(block to function)) {
            throw SecurityException("Blocked disallowed Bose BMAP [$block.$function]")
        }
        return BmapFrame(block, function, op, payload).encode()
    }
}

class BmapFramer {
    private var buf = ByteArray(0)
    fun feed(chunk: ByteArray): List<BmapFrame> {
        if (chunk.isEmpty()) return emptyList()
        buf = if (buf.size + chunk.size > MAX_RX_BUFFER) {
            chunk.takeLast(MAX_RX_BUFFER).toByteArray()
        } else {
            buf + chunk
        }
        val out = mutableListOf<BmapFrame>()
        while (buf.size >= 4) {
            val len = buf[3].toInt() and 0xFF
            if (buf.size < 4 + len) break
            out += BmapFrame(
                block = buf[0].toInt() and 0xFF,
                function = buf[1].toInt() and 0xFF,
                operator = buf[2].toInt() and 0x0F,
                payload = buf.copyOfRange(4, 4 + len),
            )
            buf = buf.copyOfRange(4 + len, buf.size)
        }
        return out
    }

    companion object {
        private const val MAX_RX_BUFFER = 4096
    }
}

class BoseBmapDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "Bose BMAP (RFCOMM)"

    private val ioLock = Any()
    private val framer = BmapFramer()
    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "Bose",
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            formFactor = catalogMatch?.ui?.formFactor
                ?: if (deviceName.contains("Earbuds", ignoreCase = true)) UiFormFactor.TWS_COMPACT else UiFormFactor.OVER_EAR,
            accentHex = catalogMatch?.ui?.accentHex ?: "#A0A8B0",
            capabilities = DeviceCapabilities(
                hasAnc = catalogMatch?.hasFeature("anc") ?: true,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: true,
                maxAncLevel = 0,
                hasFindMyBuds = false,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = listOf(
        BoseCommands.build(BoseCommands.BLK_INFO, BoseCommands.FN_BMAP_VER, BoseCommands.OP_GET),
        BoseCommands.build(BoseCommands.BLK_INFO, BoseCommands.FN_FIRMWARE, BoseCommands.OP_GET),
        BoseCommands.build(BoseCommands.BLK_STATUS, BoseCommands.FN_BATTERY, BoseCommands.OP_GET),
        BoseCommands.build(BoseCommands.BLK_SETTINGS, BoseCommands.FN_ANC_LEVEL, BoseCommands.OP_GET),
    )

    override fun onPoll(): List<ByteArray> = listOf(
        BoseCommands.build(BoseCommands.BLK_STATUS, BoseCommands.FN_BATTERY, BoseCommands.OP_GET),
    )

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (pkt in framer.feed(bytes)) {
            if (pkt.operator != BoseCommands.OP_STATUS) continue
            when (pkt.block to pkt.function) {
                BoseCommands.BLK_INFO to BoseCommands.FN_FIRMWARE -> {
                    val fw = pkt.payload.decodeToString().trim('\u0000', ' ')
                    if (fw.isNotBlank()) _state.update { it.copy(firmware = fw) }
                }
                BoseCommands.BLK_STATUS to BoseCommands.FN_BATTERY -> {
                    if (pkt.payload.isNotEmpty()) {
                        val lvl = (pkt.payload[0].toInt() and 0xFF).takeIf { it in 0..100 }
                        _state.update { it.copy(battery = BatteryStatus(single = BatteryUnit(lvl))) }
                    }
                }
                BoseCommands.BLK_SETTINGS to BoseCommands.FN_ANC_LEVEL -> {
                    if (pkt.payload.isNotEmpty()) {
                        val raw = pkt.payload[0].toInt() and 0xFF
                        val mode = when (raw) {
                            0 -> NoiseMode.OFF
                            1 -> NoiseMode.ANC
                            else -> NoiseMode.TRANSPARENCY
                        }
                        _state.update { it.copy(noiseMode = mode) }
                    }
                }
            }
        }
        _state.value != before
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            val code = when (action.mode) {
                NoiseMode.OFF -> 0x00
                NoiseMode.ANC -> 0x01
                NoiseMode.TRANSPARENCY -> 0x03
            }
            _state.update { it.copy(noiseMode = action.mode) }
            listOf(
                BoseCommands.build(
                    BoseCommands.BLK_SETTINGS,
                    BoseCommands.FN_ANC_LEVEL,
                    BoseCommands.OP_SET_GET,
                    byteArrayOf(code.toByte()),
                ),
            )
        }
        ProtocolAction.RefreshBattery, ProtocolAction.RefreshAll -> onPoll()
        else -> emptyList()
    }
}
