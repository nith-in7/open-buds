// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.sony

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
import java.io.ByteArrayOutputStream

/**
 * Pure-Kotlin Sony Tandem (MDR v2) RFCOMM driver for WH-1000XM3/4/5, WF-1000XM3/4/5, LinkBuds, etc.
 * Framing: 0x3E [escape(dataType, seq, len u32BE, payload, sum8)] 0x3C.
 * Protocol interoperability informed by GPL-3.0 open-source research (Earshot / SonyHeadphonesClient).
 */
data class TandemPacket(val dataType: Int, val seq: Int, val payload: ByteArray) {
    fun encode(): ByteArray {
        val raw = ByteArray(payload.size + 7)
        raw[0] = dataType.toByte()
        raw[1] = seq.toByte()
        val n = payload.size
        raw[2] = (n ushr 24).toByte()
        raw[3] = (n ushr 16).toByte()
        raw[4] = (n ushr 8).toByte()
        raw[5] = n.toByte()
        payload.copyInto(raw, 6)
        var sum = 0
        for (i in 0 until raw.size - 1) sum += raw[i].toInt() and 0xFF
        raw[raw.size - 1] = (sum and 0xFF).toByte()

        val out = ByteArrayOutputStream(raw.size + 8)
        out.write(START)
        for (b in raw) {
            val v = b.toInt() and 0xFF
            if (v == START || v == END || v == ESCAPE) {
                out.write(ESCAPE)
                out.write(v and 0xEF)
            } else {
                out.write(v)
            }
        }
        out.write(END)
        return out.toByteArray()
    }

    companion object {
        const val START = 0x3E
        const val END = 0x3C
        const val ESCAPE = 0x3D
        const val TYPE_ACK = 0x01
        const val TYPE_MDR_T1 = 0x0C
    }
}

object SonyCommands {
    const val CONNECT_GET_PROTOCOL_INFO = 0x00
    const val CONNECT_GET_DEVICE_INFO = 0x04
    const val CONNECT_RET_DEVICE_INFO = 0x05
    const val POWER_GET_PARAM = 0x26
    const val POWER_RET_PARAM = 0x27
    const val POWER_NTFY_PARAM = 0x29
    const val EQ_GET_PARAM = 0x56
    const val EQ_RET_PARAM = 0x57
    const val EQ_SET_PARAM = 0x58
    const val EQ_NTFY_PARAM = 0x59
    const val NCASM_GET_PARAM = 0x66
    const val NCASM_RET_PARAM = 0x67
    const val NCASM_SET_PARAM = 0x68
    const val NCASM_NTFY_PARAM = 0x69

    // Strictly excludes UPDT 0x30..0x3F and GET_TEST 0x0F
    val ALLOWED = setOf(
        CONNECT_GET_PROTOCOL_INFO,
        CONNECT_GET_DEVICE_INFO,
        POWER_GET_PARAM,
        EQ_GET_PARAM,
        EQ_SET_PARAM,
        NCASM_GET_PARAM,
        NCASM_SET_PARAM,
    )
    val writeGuard = WriteGuard<Int> { it in ALLOWED }

    fun buildT1(seq: Int, command: Int, vararg args: Int): ByteArray {
        if (!writeGuard.isAllowed(command)) {
            throw SecurityException("Blocked disallowed Sony T1 command 0x${command.toString(16)}")
        }
        val payload = ByteArray(1 + args.size)
        payload[0] = command.toByte()
        for (i in args.indices) payload[1 + i] = args[i].toByte()
        return TandemPacket(TandemPacket.TYPE_MDR_T1, seq and 1, payload).encode()
    }
}

class TandemFramer {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<TandemPacket> {
        if (chunk.isEmpty()) return emptyList()
        buf = if (buf.size + chunk.size > MAX_RX_BUFFER) {
            chunk.takeLast(MAX_RX_BUFFER).toByteArray()
        } else {
            buf + chunk
        }
        val out = mutableListOf<TandemPacket>()
        while (true) {
            val start = buf.indexOf(TandemPacket.START.toByte())
            if (start < 0) {
                buf = ByteArray(0)
                break
            }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            val end = (1 until buf.size).firstOrNull { buf[it] == TandemPacket.END.toByte() } ?: break
            val nestedStart = (1 until end).firstOrNull { buf[it] == TandemPacket.START.toByte() }
            if (nestedStart != null) {
                buf = buf.copyOfRange(nestedStart, buf.size)
                continue
            }
            val escaped = buf.copyOfRange(1, end)
            buf = buf.copyOfRange(end + 1, buf.size)
            val raw = unescape(escaped) ?: continue
            if (raw.size < 7) continue
            var sum = 0
            for (i in 0 until raw.size - 1) sum += raw[i].toInt() and 0xFF
            if ((sum and 0xFF) != (raw[raw.size - 1].toInt() and 0xFF)) continue
            val len = ((raw[2].toInt() and 0xFF) shl 24) or
                ((raw[3].toInt() and 0xFF) shl 16) or
                ((raw[4].toInt() and 0xFF) shl 8) or
                (raw[5].toInt() and 0xFF)
            if (len < 0 || raw.size != len + 7) continue
            out += TandemPacket(raw[0].toInt() and 0xFF, raw[1].toInt() and 0xFF, raw.copyOfRange(6, 6 + len))
        }
        return out
    }

    private fun unescape(bytes: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val v = bytes[i].toInt() and 0xFF
            if (v == TandemPacket.ESCAPE) {
                if (i + 1 >= bytes.size) return null
                out.write((bytes[i + 1].toInt() and 0xFF) or 0x10)
                i += 2
            } else {
                out.write(v)
                i++
            }
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAX_RX_BUFFER = 8192
    }
}

class SonyTandemDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "Sony Tandem (MDR v2)"

    private val ioLock = Any()
    private val framer = TandemFramer()
    private val pendingTx = mutableListOf<ByteArray>()
    private var seq = 0

    private val presets = listOf(
        EqPreset(0x00, "Off"),
        EqPreset(0x01, "Bright"),
        EqPreset(0x02, "Excited"),
        EqPreset(0x03, "Mellow"),
        EqPreset(0x04, "Relaxed"),
        EqPreset(0x05, "Vocal"),
        EqPreset(0x06, "Treble Boost"),
        EqPreset(0x07, "Bass Boost"),
    )

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "Sony",
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            eqPresets = presets,
            formFactor = catalogMatch?.ui?.formFactor
                ?: if (deviceName.contains("WH-", ignoreCase = true)) UiFormFactor.OVER_EAR else UiFormFactor.TWS_COMPACT,
            accentHex = catalogMatch?.ui?.accentHex ?: "#D8A25E",
            capabilities = DeviceCapabilities(
                hasAnc = catalogMatch?.hasFeature("anc") ?: true,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: true,
                maxTransparencyLevel = if (catalogMatch?.hasFeature("ambient") != false) 20 else 0,
                hasHardwareEq = catalogMatch?.hasFeature("equalizer") ?: true,
                hasFindMyBuds = false,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    private fun nextSeq(): Int = synchronized(ioLock) {
        val s = seq
        seq = seq xor 1
        s
    }

    override fun onConnect(): List<ByteArray> = listOf(
        SonyCommands.buildT1(nextSeq(), SonyCommands.CONNECT_GET_PROTOCOL_INFO, 0x00),
        SonyCommands.buildT1(nextSeq(), SonyCommands.CONNECT_GET_DEVICE_INFO, 0x01), // model name
        SonyCommands.buildT1(nextSeq(), SonyCommands.CONNECT_GET_DEVICE_INFO, 0x02), // firmware
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_PARAM, 0x00), // single battery
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_PARAM, 0x01), // L/R battery
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_PARAM, 0x02), // Case battery
        SonyCommands.buildT1(nextSeq(), SonyCommands.NCASM_GET_PARAM, 0x17), // NC/ASM
        SonyCommands.buildT1(nextSeq(), SonyCommands.EQ_GET_PARAM, 0x00), // EQ preset
    )

    override fun onPoll(): List<ByteArray> = listOf(
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_PARAM, 0x00),
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_PARAM, 0x01),
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_PARAM, 0x02),
    )

    override fun drainPendingTx(): List<ByteArray> = synchronized(ioLock) {
        if (pendingTx.isEmpty()) return emptyList()
        val copy = pendingTx.toList()
        pendingTx.clear()
        copy
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (pkt in framer.feed(bytes)) {
            if (pkt.dataType != TandemPacket.TYPE_ACK) {
                pendingTx += TandemPacket(TandemPacket.TYPE_ACK, 1 - (pkt.seq and 1), ByteArray(0)).encode()
            }
            if (pkt.dataType == TandemPacket.TYPE_MDR_T1 && pkt.payload.size >= 2) {
                handleT1(pkt.payload)
            }
        }
        _state.value != before
    }

    private fun handleT1(p: ByteArray) {
        val cmd = p[0].toInt() and 0xFF
        val type = p[1].toInt() and 0xFF
        when (cmd) {
            SonyCommands.CONNECT_RET_DEVICE_INFO -> {
                if (p.size >= 3) {
                    val len = p[2].toInt() and 0xFF
                    if (p.size >= 3 + len) {
                        val str = p.copyOfRange(3, 3 + len).decodeToString().trim()
                        if (type == 0x01 && str.isNotBlank()) _state.update { it.copy(modelName = str) }
                        if (type == 0x02 && str.isNotBlank()) _state.update { it.copy(firmware = str) }
                    }
                }
            }
            SonyCommands.POWER_RET_PARAM, SonyCommands.POWER_NTFY_PARAM -> {
                when (type) {
                    0x00 -> if (p.size >= 4) {
                        val lvl = (p[2].toInt() and 0xFF).takeIf { it in 0..100 }
                        val chg = lvl != null && (p[3].toInt() and 0xFF) == 1
                        _state.update { it.copy(battery = it.battery.copy(single = BatteryUnit(lvl, chg))) }
                    }
                    0x01 -> if (p.size >= 6) {
                        val lLvl = (p[2].toInt() and 0xFF).takeIf { it in 0..100 }
                        val lChg = lLvl != null && (p[3].toInt() and 0xFF) == 1
                        val rLvl = (p[4].toInt() and 0xFF).takeIf { it in 0..100 }
                        val rChg = rLvl != null && (p[5].toInt() and 0xFF) == 1
                        _state.update {
                            it.copy(
                                battery = it.battery.copy(
                                    left = BatteryUnit(lLvl, lChg),
                                    right = BatteryUnit(rLvl, rChg),
                                ),
                            )
                        }
                    }
                    0x02 -> if (p.size >= 4) {
                        val cLvl = (p[2].toInt() and 0xFF).takeIf { it in 0..100 }
                        val cChg = cLvl != null && (p[3].toInt() and 0xFF) == 1
                        _state.update { it.copy(battery = it.battery.copy(case = BatteryUnit(cLvl, cChg))) }
                    }
                }
            }
            SonyCommands.NCASM_RET_PARAM, SonyCommands.NCASM_NTFY_PARAM -> {
                if (p.size >= 5) {
                    val enabled = (p[2].toInt() and 0xFF) != 0
                    val ncAsm = p[3].toInt() and 0xFF
                    val mode = when {
                        !enabled -> NoiseMode.OFF
                        ncAsm == 0 -> NoiseMode.ANC
                        else -> NoiseMode.TRANSPARENCY
                    }
                    _state.update { it.copy(noiseMode = mode) }
                }
            }
            SonyCommands.EQ_RET_PARAM, SonyCommands.EQ_NTFY_PARAM -> {
                if (p.size >= 3) {
                    val presetId = p[2].toInt() and 0xFF
                    _state.update { it.copy(activeEqPresetId = presetId) }
                }
            }
        }
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            val asmLevel = (action.level ?: _state.value.transparencyLevel.takeIf { it > 0 } ?: 20).coerceIn(1, 20)
            _state.update {
                it.copy(
                    noiseMode = action.mode,
                    transparencyLevel = if (action.mode == NoiseMode.TRANSPARENCY) asmLevel else it.transparencyLevel,
                )
            }
            val (onOff, ncAsm, asmLvl) = when (action.mode) {
                NoiseMode.OFF -> Triple(0x00, 0x00, 0x00)
                NoiseMode.ANC -> Triple(0x01, 0x00, 0x00)
                NoiseMode.TRANSPARENCY -> Triple(0x01, 0x01, asmLevel)
            }
            listOf(
                SonyCommands.buildT1(nextSeq(), SonyCommands.NCASM_SET_PARAM, 0x17, onOff, ncAsm, 0x00, asmLvl),
            )
        }
        is ProtocolAction.SetEqPreset -> {
            _state.update { it.copy(activeEqPresetId = action.presetId) }
            listOf(SonyCommands.buildT1(nextSeq(), SonyCommands.EQ_SET_PARAM, 0x00, action.presetId, 0x00))
        }
        ProtocolAction.RefreshBattery, ProtocolAction.RefreshAll -> onPoll()
        else -> emptyList()
    }
}
