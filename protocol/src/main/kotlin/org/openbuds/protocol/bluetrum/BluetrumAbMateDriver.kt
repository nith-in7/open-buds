// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.bluetrum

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
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.WriteGuard
import org.openbuds.protocol.catalog.ModelSpec

/**
 * Pure-Kotlin Bluetrum AB-Mate (`0xAB 0x23`) driver for Noise / Bluetrum-chipset earbuds
 * (SIG Company ID 0x0642) over either Classic RFCOMM SPP (with 2-byte AB-Mate CRC-16) or
 * BLE GATT (`0xFF01` / `0xFDB3`).
 *
 * Protocol interoperability informed by open-source Bluetrum AB-Mate documentation.
 */
data class AbMateFrame(
    val seq: Int,
    val cmd: Int,
    val type: Int,
    val payload: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is AbMateFrame && seq == other.seq && cmd == other.cmd && type == other.type && payload.contentEquals(other.payload)

    override fun hashCode(): Int = ((seq * 31 + cmd) * 31 + type) * 31 + payload.contentHashCode()
}

object AbMateCommands {
    const val SERVICE_FF01 = "0000ff01-0000-1000-8000-00805f9b34fb"
    const val WRITE_FF16 = "0000ff16-0000-1000-8000-00805f9b34fb"
    const val NOTIFY_FF18 = "0000ff18-0000-1000-8000-00805f9b34fb"

    const val SERVICE_FDB3 = "0000fdb3-0000-1000-8000-00805f9b34fb"
    const val WRITE_FDB3 = "0000ff17-0000-1000-8000-00805f9b34fb"

    const val TAG_HIGH = 0xAB
    const val TAG_LOW = 0x23
    const val HEADER_LEN = 7

    const val TYPE_REQUEST = 0x01
    const val TYPE_RESPONSE = 0x02
    const val TYPE_NOTIFY = 0x03

    // Commands
    const val CMD_EQ_SET = 0x20
    const val CMD_MODE_SET = 0x25
    const val CMD_IN_EAR_SET = 0x26
    const val CMD_DEVICE_INFO_GET = 0x27
    const val CMD_DEVICE_INFO_NOTIFY = 0x28
    const val CMD_DEVICE_FIND = 0x2A
    const val CMD_ANC_SET = 0x2C
    const val CMD_ANC_LEVEL_SET = 0x30
    const val CMD_TP_LEVEL_SET = 0x31
    const val CMD_V3D_AUDIO_SET = 0x32

    // Device Info TLV types (0x27 / 0x28)
    const val INFO_POWER = 0x01
    const val INFO_VERSION = 0x02
    const val INFO_BT_NAME = 0x03
    const val INFO_EQ = 0x04
    const val INFO_LATENCY_MODE = 0x08
    const val INFO_IN_EAR_EN = 0x09
    const val INFO_ANC = 0x0C
    const val INFO_V3D_AUDIO = 0x18

    // Strict allow-list: blocks 0x24 Reset, 0x2F Clear Pairing, 0x23 PowerOff, 0x2D Rename, 0xA0..A3 OTA.
    val ALLOWED_COMMANDS = setOf(
        CMD_EQ_SET,
        CMD_MODE_SET,
        CMD_IN_EAR_SET,
        CMD_DEVICE_INFO_GET,
        CMD_DEVICE_FIND,
        CMD_ANC_SET,
        CMD_ANC_LEVEL_SET,
        CMD_TP_LEVEL_SET,
        CMD_V3D_AUDIO_SET,
    )
    val writeGuard = WriteGuard<Int> { it in ALLOWED_COMMANDS }

    fun crc16(data: ByteArray, length: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in 0 until length) {
            crc = ((crc ushr 8) or (crc shl 8)) and 0xFFFF
            crc = crc xor (data[i].toInt() and 0xFF)
            crc = crc xor ((crc and 0xFF) ushr 4)
            crc = crc xor ((crc shl 12) and 0xFFFF)
            crc = crc xor (((crc and 0xFF) shl 5) and 0xFFFF)
        }
        return crc and 0xFFFF
    }

    fun buildPacket(
        cmd: Int,
        seq: Int,
        payload: ByteArray = ByteArray(0),
        appendCrc16: Boolean = false,
    ): ByteArray {
        if (!writeGuard.isAllowed(cmd)) {
            throw SecurityException("Blocked disallowed AB-Mate command 0x${cmd.toString(16)}")
        }
        require(payload.size <= 250) { "AB-Mate payload too long: ${payload.size}" }
        val base = ByteArray(HEADER_LEN + payload.size)
        base[0] = TAG_HIGH.toByte()
        base[1] = TAG_LOW.toByte()
        base[2] = (seq and 0x0F).toByte()
        base[3] = cmd.toByte()
        base[4] = TYPE_REQUEST.toByte()
        base[5] = 0x00 // single frame
        base[6] = payload.size.toByte()
        payload.copyInto(base, HEADER_LEN)
        if (!appendCrc16) return base

        val crc = crc16(base)
        return base + byteArrayOf((crc and 0xFF).toByte(), ((crc ushr 8) and 0xFF).toByte())
    }
}

class AbMateFramer {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<AbMateFrame> {
        if (chunk.isEmpty()) return emptyList()
        buf = if (buf.size + chunk.size > MAX_BUFFER) {
            chunk.takeLast(MAX_BUFFER).toByteArray()
        } else {
            buf + chunk
        }
        val out = mutableListOf<AbMateFrame>()
        while (buf.size >= AbMateCommands.HEADER_LEN) {
            val start = findStart()
            if (start < 0) {
                buf = if (buf.isNotEmpty() && buf.last() == AbMateCommands.TAG_HIGH.toByte()) {
                    byteArrayOf(buf.last())
                } else {
                    ByteArray(0)
                }
                break
            }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < AbMateCommands.HEADER_LEN) break

            val payLen = buf[6].toInt() and 0xFF
            if (payLen > 250) {
                buf = buf.copyOfRange(1, buf.size)
                continue
            }
            val baseLen = AbMateCommands.HEADER_LEN + payLen
            if (buf.size < baseLen) break

            // If 2 extra CRC bytes exist and match AB-Mate SPP CRC-16, consume baseLen + 2
            var consumeLen = baseLen
            if (buf.size >= baseLen + 2) {
                val expectedCrc = AbMateCommands.crc16(buf, baseLen)
                val actualCrc = (buf[baseLen].toInt() and 0xFF) or ((buf[baseLen + 1].toInt() and 0xFF) shl 8)
                if (expectedCrc == actualCrc) {
                    consumeLen = baseLen + 2
                }
            }

            val seq = buf[2].toInt() and 0x0F
            val cmd = buf[3].toInt() and 0xFF
            val type = buf[4].toInt() and 0xFF
            val payload = buf.copyOfRange(AbMateCommands.HEADER_LEN, baseLen)
            buf = buf.copyOfRange(consumeLen, buf.size)
            out += AbMateFrame(seq = seq, cmd = cmd, type = type, payload = payload)
        }
        return out
    }

    private fun findStart(): Int {
        for (i in 0 until buf.size - 1) {
            if (buf[i] == AbMateCommands.TAG_HIGH.toByte() && buf[i + 1] == AbMateCommands.TAG_LOW.toByte()) {
                return i
            }
        }
        return -1
    }

    companion object {
        private const val MAX_BUFFER = 4096
    }
}

class BluetrumAbMateDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
    private val useSppCrc: Boolean = true,
) : EarbudDriver {

    override val driverName: String = "Bluetrum AB-Mate (${if (useSppCrc) "SPP" else "BLE"})"

    private val ioLock = Any()
    private val framer = AbMateFramer()
    private var seq = 0
    private var pollTick = 0

    private val eqPresets = listOf(
        EqPreset(0, "Normal"),
        EqPreset(1, "Pop"),
        EqPreset(2, "Rock"),
        EqPreset(3, "Jazz"),
        EqPreset(4, "Classic"),
        EqPreset(5, "Country"),
    )
    private val eqFreqs = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    private val initialBrand = catalogMatch?.brand ?: if (deviceName.contains("noise", ignoreCase = true)) "Noise" else "Bluetrum"

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = initialBrand,
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            eqPresets = eqPresets,
            customEqBands = eqFreqs.map { EqBand(it, 0f) },
            formFactor = catalogMatch?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
            accentHex = catalogMatch?.ui?.accentHex ?: "#D8FF00",
            // Keep hardware toggles hidden until the headset actually replies with AB-Mate TLVs.
            capabilities = DeviceCapabilities(),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    private fun nextSeq(): Int = synchronized(ioLock) {
        val cur = seq
        seq = (seq + 1) and 0x0F
        cur
    }

    private fun queryInfoPacket(): ByteArray {
        val types = byteArrayOf(
            AbMateCommands.INFO_POWER.toByte(), 0x00,
            AbMateCommands.INFO_VERSION.toByte(), 0x00,
            AbMateCommands.INFO_BT_NAME.toByte(), 0x00,
            AbMateCommands.INFO_EQ.toByte(), 0x00,
            AbMateCommands.INFO_LATENCY_MODE.toByte(), 0x00,
            AbMateCommands.INFO_IN_EAR_EN.toByte(), 0x00,
            AbMateCommands.INFO_ANC.toByte(), 0x00,
            AbMateCommands.INFO_V3D_AUDIO.toByte(), 0x00,
        )
        return AbMateCommands.buildPacket(
            cmd = AbMateCommands.CMD_DEVICE_INFO_GET,
            seq = nextSeq(),
            payload = types,
            appendCrc16 = useSppCrc,
        )
    }

    override fun onConnect(): List<ByteArray> = listOf(queryInfoPacket())

    override fun onPoll(): List<ByteArray> {
        val tick = synchronized(ioLock) { ++pollTick }
        if (tick % 2 == 0) return listOf(queryInfoPacket())
        return listOf(
            AbMateCommands.buildPacket(
                cmd = AbMateCommands.CMD_DEVICE_INFO_GET,
                seq = nextSeq(),
                payload = byteArrayOf(AbMateCommands.INFO_POWER.toByte(), 0x00),
                appendCrc16 = useSppCrc,
            ),
        )
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (frame in framer.feed(bytes)) {
            if (frame.type != AbMateCommands.TYPE_RESPONSE && frame.type != AbMateCommands.TYPE_NOTIFY) continue
            when (frame.cmd) {
                AbMateCommands.CMD_DEVICE_INFO_GET,
                AbMateCommands.CMD_DEVICE_INFO_NOTIFY,
                -> {
                    _state.update { it.copy(capabilities = it.capabilities.copy(hasFindMyBuds = true)) }
                    parseDeviceInfoTlv(frame.payload)
                }
                AbMateCommands.CMD_ANC_SET -> {
                    if (frame.type == AbMateCommands.TYPE_NOTIFY && frame.payload.isNotEmpty()) {
                        applyAncCode(frame.payload[0].toInt() and 0xFF)
                    }
                }
                AbMateCommands.CMD_EQ_SET -> {
                    if (frame.type == AbMateCommands.TYPE_NOTIFY && frame.payload.size >= 11) {
                        parseEqPayload(frame.payload)
                    }
                }
            }
        }
        _state.value != before
    }

    private fun parseDeviceInfoTlv(p: ByteArray) {
        var i = 0
        while (i + 1 < p.size) {
            val t = p[i].toInt() and 0xFF
            val len = p[i + 1].toInt() and 0xFF
            i += 2
            if (len == 0) continue
            if (i + len > p.size) break
            val v = p.copyOfRange(i, i + len)
            i += len
            when (t) {
                AbMateCommands.INFO_POWER -> {
                    val left = v.getOrNull(0)?.let { decodeBatt(it.toInt() and 0xFF) }
                    val right = v.getOrNull(1)?.let { decodeBatt(it.toInt() and 0xFF) }
                    val caseUnit = v.getOrNull(2)?.let { decodeBatt(it.toInt() and 0xFF) }
                    _state.update { s ->
                        s.copy(
                            battery = BatteryStatus(
                                left = left ?: s.battery.left,
                                right = right ?: s.battery.right,
                                case = caseUnit ?: s.battery.case,
                            ),
                        )
                    }
                }
                AbMateCommands.INFO_VERSION -> if (v.size >= 3) {
                    val fw = "${v[0].toInt() and 0xFF}.${v[1].toInt() and 0xFF}.${v[2].toInt() and 0xFF}"
                    _state.update { it.copy(firmware = fw) }
                }
                AbMateCommands.INFO_BT_NAME -> {
                    val name = v.decodeToString().trim('\u0000', ' ')
                    if (name.isNotBlank()) _state.update { it.copy(modelName = name) }
                }
                AbMateCommands.INFO_EQ -> parseEqPayload(v)
                AbMateCommands.INFO_LATENCY_MODE -> if (v.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            lowLatency = (v[0].toInt() and 0xFF) != 0,
                            capabilities = it.capabilities.copy(hasLowLatency = true),
                        )
                    }
                }
                AbMateCommands.INFO_IN_EAR_EN -> if (v.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            wearDetection = (v[0].toInt() and 0xFF) != 0,
                            capabilities = it.capabilities.copy(hasWearDetection = true),
                        )
                    }
                }
                AbMateCommands.INFO_ANC -> if (v.isNotEmpty()) {
                    applyAncCode(v[0].toInt() and 0xFF)
                }
                AbMateCommands.INFO_V3D_AUDIO -> if (v.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            spatialAudio = (v[0].toInt() and 0xFF) != 0,
                            capabilities = it.capabilities.copy(hasSpatialAudio = true),
                        )
                    }
                }
            }
        }
    }

    private fun decodeBatt(raw: Int): BatteryUnit? {
        val pct = raw and 0x7F
        if (pct !in 0..100) return null
        return BatteryUnit(percent = pct, charging = (raw and 0x80) != 0)
    }

    private fun applyAncCode(code: Int) {
        val mode = when (code) {
            1 -> NoiseMode.ANC
            2 -> NoiseMode.TRANSPARENCY
            else -> NoiseMode.OFF
        }
        _state.update {
            it.copy(
                noiseMode = mode,
                capabilities = it.capabilities.copy(hasAnc = true, hasTransparency = true),
            )
        }
    }

    private fun parseEqPayload(v: ByteArray) {
        if (v.size < 11) return
        val mode = v[0].toInt() and 0xFF
        val bands = (0 until 10).map { idx ->
            val gain = ((v[1 + idx].toInt() and 0xFF) - 12).coerceIn(-12, 12).toFloat()
            EqBand(freqHz = eqFreqs[idx], gainDb = gain)
        }
        _state.update {
            it.copy(
                activeEqPresetId = mode.takeIf { id -> id in eqPresets.indices },
                customEqBands = bands,
                capabilities = it.capabilities.copy(hasHardwareEq = true, hasCustomHardwareEq = true),
            )
        }
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            val code = when (action.mode) {
                NoiseMode.OFF -> 0
                NoiseMode.ANC -> 1
                NoiseMode.TRANSPARENCY -> 2
            }
            _state.update { it.copy(noiseMode = action.mode) }
            listOf(
                AbMateCommands.buildPacket(
                    AbMateCommands.CMD_ANC_SET,
                    nextSeq(),
                    byteArrayOf(code.toByte()),
                    appendCrc16 = useSppCrc,
                ),
            )
        }
        is ProtocolAction.SetLowLatency -> {
            _state.update { it.copy(lowLatency = action.enabled) }
            listOf(
                AbMateCommands.buildPacket(
                    AbMateCommands.CMD_MODE_SET,
                    nextSeq(),
                    byteArrayOf(if (action.enabled) 1 else 0),
                    appendCrc16 = useSppCrc,
                ),
            )
        }
        is ProtocolAction.SetWearDetection -> {
            _state.update { it.copy(wearDetection = action.enabled) }
            listOf(
                AbMateCommands.buildPacket(
                    AbMateCommands.CMD_IN_EAR_SET,
                    nextSeq(),
                    byteArrayOf(if (action.enabled) 1 else 0),
                    appendCrc16 = useSppCrc,
                ),
            )
        }
        is ProtocolAction.SetSpatialAudio -> {
            _state.update { it.copy(spatialAudio = action.enabled) }
            listOf(
                AbMateCommands.buildPacket(
                    AbMateCommands.CMD_V3D_AUDIO_SET,
                    nextSeq(),
                    byteArrayOf(if (action.enabled) 1 else 0),
                    appendCrc16 = useSppCrc,
                ),
            )
        }
        is ProtocolAction.SetEqPreset -> {
            val id = action.presetId.coerceIn(0, eqPresets.lastIndex)
            _state.update { it.copy(activeEqPresetId = id) }
            val payload = ByteArray(12).apply {
                this[0] = 10
                this[1] = id.toByte()
                for (i in 0 until 10) this[2 + i] = 12
            }
            listOf(AbMateCommands.buildPacket(AbMateCommands.CMD_EQ_SET, nextSeq(), payload, appendCrc16 = useSppCrc))
        }
        is ProtocolAction.SetCustomEq -> {
            val payload = ByteArray(12).apply {
                this[0] = 10
                this[1] = 0x20.toByte()
                for (i in 0 until 10) {
                    val g = kotlin.math.round(action.gainsDb.getOrElse(i) { 0f }).toInt().coerceIn(-12, 12)
                    this[2 + i] = (g + 12).toByte()
                }
            }
            _state.update {
                it.copy(
                    customEqBands = (0 until 10).map { i ->
                        EqBand(eqFreqs[i], ((payload[2 + i].toInt() and 0xFF) - 12).toFloat())
                    },
                )
            }
            listOf(AbMateCommands.buildPacket(AbMateCommands.CMD_EQ_SET, nextSeq(), payload, appendCrc16 = useSppCrc))
        }
        is ProtocolAction.RingEarbuds -> {
            val side = when {
                action.left && action.right -> 3
                action.left -> 1
                action.right -> 2
                else -> 0
            }
            listOf(
                AbMateCommands.buildPacket(
                    AbMateCommands.CMD_DEVICE_FIND,
                    nextSeq(),
                    byteArrayOf(side.toByte()),
                    appendCrc16 = useSppCrc,
                ),
            )
        }
        ProtocolAction.RefreshBattery -> onPoll()
        ProtocolAction.RefreshAll -> onConnect()
        else -> emptyList()
    }

    override fun onHandshakeTimeout() {
        _state.update { it.copy(capabilities = DeviceCapabilities()) }
    }
}
