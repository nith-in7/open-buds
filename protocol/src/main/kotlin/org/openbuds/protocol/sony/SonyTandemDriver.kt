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
import org.openbuds.protocol.EqBand
import org.openbuds.protocol.EqPreset
import kotlin.math.roundToInt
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
    const val CONNECT_RET_PROTOCOL_INFO = 0x01
    const val CONNECT_GET_CAPABILITY_INFO = 0x02
    const val CONNECT_RET_CAPABILITY_INFO = 0x03
    const val CONNECT_GET_DEVICE_INFO = 0x04
    const val CONNECT_RET_DEVICE_INFO = 0x05
    const val CONNECT_GET_SUPPORT_FUNCTION = 0x06
    const val CONNECT_RET_SUPPORT_FUNCTION = 0x07
    const val COMMON_GET_BATTERY_LEVEL = 0x10
    const val COMMON_RET_BATTERY_LEVEL = 0x11
    const val COMMON_NTFY_BATTERY_LEVEL = 0x13
    const val POWER_GET_STATUS = 0x22
    const val POWER_RET_STATUS = 0x23
    const val POWER_NTFY_STATUS = 0x25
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
        CONNECT_GET_CAPABILITY_INFO,
        CONNECT_GET_DEVICE_INFO,
        CONNECT_GET_SUPPORT_FUNCTION,
        COMMON_GET_BATTERY_LEVEL,
        POWER_GET_STATUS,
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
    private var ncAsmInquiredType: Int = 0x17
    private var lastAsmId: Int = 0x00
    private var eqInquiredType: Int = 0x00
    private var clearBassRaw: Int = 0

    private val sonyBandFreqs = listOf(400, 1000, 2500, 6300, 16000)

    private val presets = listOf(
        EqPreset(0x00, "Off"),
        EqPreset(0x10, "Bright"),
        EqPreset(0x11, "Excited"),
        EqPreset(0x12, "Mellow"),
        EqPreset(0x13, "Relaxed"),
        EqPreset(0x14, "Vocal"),
        EqPreset(0x15, "Treble Boost"),
        EqPreset(0x16, "Bass Boost"),
        EqPreset(0x17, "Speech"),
        EqPreset(0xA0, "Custom"),
        EqPreset(0xA1, "Custom 1"),
        EqPreset(0xA2, "Custom 2"),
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
        SonyCommands.buildT1(nextSeq(), SonyCommands.CONNECT_GET_CAPABILITY_INFO, 0x00),
        SonyCommands.buildT1(nextSeq(), SonyCommands.CONNECT_GET_SUPPORT_FUNCTION, 0x00),
        SonyCommands.buildT1(nextSeq(), SonyCommands.CONNECT_GET_DEVICE_INFO, 0x01), // model name
        SonyCommands.buildT1(nextSeq(), SonyCommands.CONNECT_GET_DEVICE_INFO, 0x02), // firmware
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_STATUS, 0x00), // single battery (v2)
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_STATUS, 0x01), // L/R battery (v2)
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_STATUS, 0x02), // Case battery (v2)
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_STATUS, 0x0A), // single battery w/ threshold (v2)
        SonyCommands.buildT1(nextSeq(), SonyCommands.NCASM_GET_PARAM, 0x17), // NC/ASM
        SonyCommands.buildT1(nextSeq(), SonyCommands.EQ_GET_PARAM, 0x00), // EQ preset
    )

    override fun onPoll(): List<ByteArray> = listOf(
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_STATUS, 0x00),
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_STATUS, 0x01),
        SonyCommands.buildT1(nextSeq(), SonyCommands.POWER_GET_STATUS, 0x02),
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
            SonyCommands.CONNECT_RET_SUPPORT_FUNCTION -> {
                if (p.size >= 3) {
                    val count = p[2].toInt() and 0xFF
                    if (count > 0 && p.size >= 3 + count * 2) {
                        val funcIds = (0 until count).map { i -> p[3 + i * 2].toInt() and 0xFF }.toSet()
                        val hasAncFunc = funcIds.any { it in setOf(0x61, 0x62, 0x68, 0x69, 0x6A) }
                        val hasAsmFunc = funcIds.any { it in setOf(0x62, 0x63, 0x69, 0x6A, 0x6B) }
                        val hasEqFunc = funcIds.any { it in 0x50..0x53 }
                        _state.update {
                            it.copy(
                                capabilities = it.capabilities.copy(
                                    hasAnc = hasAncFunc,
                                    hasTransparency = hasAsmFunc,
                                    maxTransparencyLevel = if (hasAsmFunc) 20 else 0,
                                    hasHardwareEq = hasEqFunc,
                                ),
                            )
                        }
                    }
                }
            }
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
            SonyCommands.POWER_RET_STATUS,
            SonyCommands.POWER_NTFY_STATUS,
            SonyCommands.COMMON_RET_BATTERY_LEVEL,
            SonyCommands.COMMON_NTFY_BATTERY_LEVEL,
            SonyCommands.POWER_RET_PARAM,
            SonyCommands.POWER_NTFY_PARAM,
            -> {
                when (type) {
                    0x00, 0x0A -> if (p.size >= 4) {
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
                    0x0B -> if (p.size >= 8) {
                        val lLvl = (p[2].toInt() and 0xFF).takeIf { it in 0..100 }
                        val lChg = lLvl != null && (p[3].toInt() and 0xFF) == 1
                        val rLvl = (p[5].toInt() and 0xFF).takeIf { it in 0..100 }
                        val rChg = rLvl != null && (p[6].toInt() and 0xFF) == 1
                        _state.update {
                            it.copy(
                                battery = it.battery.copy(
                                    left = BatteryUnit(lLvl, lChg),
                                    right = BatteryUnit(rLvl, rChg),
                                ),
                            )
                        }
                    }
                    0x02, 0x0C -> if (p.size >= 4) {
                        val cLvl = (p[2].toInt() and 0xFF).takeIf { it in 0..100 }
                        val cChg = cLvl != null && (p[3].toInt() and 0xFF) == 1
                        _state.update { it.copy(battery = it.battery.copy(case = BatteryUnit(cLvl, cChg))) }
                    }
                }
            }
            SonyCommands.NCASM_RET_PARAM, SonyCommands.NCASM_NTFY_PARAM -> {
                if (p.size >= 7 && type == 0x17) {
                    // MDR v2 (0x17 NC_ON_OFF_AND_ASM_SEAMLESS):
                    // [cmd, 0x17, valueChangeStatus(1=changed), ncAsmEffect(0=OFF,1=ON), ncAsmMode(0=ANC,1=ASM), asmId, asmLevel(1..20)]
                    ncAsmInquiredType = type
                    val enabled = (p[3].toInt() and 0xFF) != 0
                    val ncAsmMode = p[4].toInt() and 0xFF
                    lastAsmId = p[5].toInt() and 0xFF
                    val parsedLevel = (p[6].toInt() and 0xFF).takeIf { it in 1..20 }
                    val mode = when {
                        !enabled -> NoiseMode.OFF
                        ncAsmMode == 0 -> NoiseMode.ANC
                        else -> NoiseMode.TRANSPARENCY
                    }
                    _state.update {
                        it.copy(
                            noiseMode = mode,
                            transparencyLevel = parsedLevel ?: it.transparencyLevel,
                        )
                    }
                } else if (p.size >= 5) {
                    ncAsmInquiredType = type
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
                    eqInquiredType = type
                    val presetId = p[2].toInt() and 0xFF
                    if (p.size >= 10 && (p[3].toInt() and 0xFF) == 6) {
                        clearBassRaw = ((p[4].toInt() and 0xFF) - 10).coerceIn(-10, 10)
                        val bands = sonyBandFreqs.mapIndexed { idx, freq ->
                            EqBand(freq, ((p[5 + idx].toInt() and 0xFF) - 10).coerceIn(-10, 10).toFloat())
                        }
                        _state.update {
                            it.copy(
                                activeEqPresetId = presetId,
                                customEqBands = bands,
                                bassWaveEnabled = clearBassRaw != 0,
                                bassWaveLevel = (clearBassRaw / 2).coerceIn(-5, 5),
                                capabilities = it.capabilities.copy(
                                    hasHardwareEq = true,
                                    hasCustomHardwareEq = true,
                                    hasBassWave = true,
                                ),
                            )
                        }
                    } else {
                        _state.update { it.copy(activeEqPresetId = presetId) }
                    }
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
            val (effectOn, ncAsmMode, asmLvl) = when (action.mode) {
                NoiseMode.OFF -> Triple(0x00, 0x00, asmLevel)
                NoiseMode.ANC -> Triple(0x01, 0x00, asmLevel)
                NoiseMode.TRANSPARENCY -> Triple(0x01, 0x01, asmLevel)
            }
            listOf(
                SonyCommands.buildT1(
                    nextSeq(),
                    SonyCommands.NCASM_SET_PARAM,
                    ncAsmInquiredType,
                    0x01, // valueChangeStatus = CHANGED
                    effectOn, // ncAsmTotalEffect: 0=OFF, 1=ON
                    ncAsmMode, // ncAsmMode: 0=ANC, 1=TRANSPARENCY
                    lastAsmId, // asmId: 0=NORMAL, 1=VOICE
                    asmLvl,
                ),
            )
        }
        is ProtocolAction.SetEqPreset -> {
            _state.update { it.copy(activeEqPresetId = action.presetId) }
            listOf(SonyCommands.buildT1(nextSeq(), SonyCommands.EQ_SET_PARAM, eqInquiredType, action.presetId, 0x00))
        }
        is ProtocolAction.SetCustomEq -> {
            val currentPreset = _state.value.activeEqPresetId ?: 0x00
            val padded = List(5) { idx -> (action.gainsDb.getOrNull(idx) ?: 0f).roundToInt().coerceIn(-10, 10) }
            val allZero = padded.all { it == 0 } && clearBassRaw == 0
            val targetPreset = when {
                currentPreset == 0x00 && allZero -> 0x00
                currentPreset in setOf(0xA0, 0xA1, 0xA2) -> currentPreset
                else -> 0xA0 // Custom
            }
            val bands = sonyBandFreqs.mapIndexed { idx, freq -> EqBand(freq, padded[idx].toFloat()) }
            _state.update { it.copy(activeEqPresetId = targetPreset, customEqBands = bands) }
            if (targetPreset == 0x00) {
                listOf(SonyCommands.buildT1(nextSeq(), SonyCommands.EQ_SET_PARAM, eqInquiredType, 0x00, 0x00))
            } else {
                listOf(
                    SonyCommands.buildT1(
                        nextSeq(),
                        SonyCommands.EQ_SET_PARAM,
                        eqInquiredType,
                        targetPreset,
                        0x06,
                        (clearBassRaw + 10).coerceIn(0, 20),
                        (padded[0] + 10).coerceIn(0, 20),
                        (padded[1] + 10).coerceIn(0, 20),
                        (padded[2] + 10).coerceIn(0, 20),
                        (padded[3] + 10).coerceIn(0, 20),
                        (padded[4] + 10).coerceIn(0, 20),
                    ),
                )
            }
        }
        is ProtocolAction.SetBassWave -> {
            val nextEnabled = action.enabled ?: true
            val nextUiLevel = when {
                !nextEnabled -> 0
                action.level != null -> action.level.coerceIn(-5, 5)
                _state.value.bassWaveLevel != 0 -> _state.value.bassWaveLevel
                else -> 2 // sensible default (+4 Sony Clear Bass) when toggling on from 0
            }
            clearBassRaw = if (nextEnabled) (nextUiLevel * 2).coerceIn(-10, 10) else 0
            val currentPreset = _state.value.activeEqPresetId ?: 0x00
            val targetPreset = if (currentPreset in setOf(0xA0, 0xA1, 0xA2)) currentPreset else 0xA0
            val currentBands = List(5) { idx ->
                (_state.value.customEqBands.getOrNull(idx)?.gainDb ?: 0f).roundToInt().coerceIn(-10, 10)
            }
            _state.update {
                it.copy(
                    activeEqPresetId = targetPreset,
                    bassWaveEnabled = nextEnabled,
                    bassWaveLevel = nextUiLevel,
                )
            }
            listOf(
                SonyCommands.buildT1(
                    nextSeq(),
                    SonyCommands.EQ_SET_PARAM,
                    eqInquiredType,
                    targetPreset,
                    0x06,
                    (clearBassRaw + 10).coerceIn(0, 20),
                    (currentBands[0] + 10).coerceIn(0, 20),
                    (currentBands[1] + 10).coerceIn(0, 20),
                    (currentBands[2] + 10).coerceIn(0, 20),
                    (currentBands[3] + 10).coerceIn(0, 20),
                    (currentBands[4] + 10).coerceIn(0, 20),
                ),
            )
        }
        ProtocolAction.RefreshBattery, ProtocolAction.RefreshAll -> onPoll()
        else -> emptyList()
    }
}
