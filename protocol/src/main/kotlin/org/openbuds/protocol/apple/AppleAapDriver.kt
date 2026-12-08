// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.apple

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.AncSubMode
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
 * Pure-Kotlin Apple Accessory Protocol (AAP / AACP) driver for AirPods & Apple-chip Beats.
 *
 * Wire format: `04 00 04 00 <opcode u16 LE> <data>` over Classic L2CAP PSM 0x1001.
 * Also accepts passive BLE Continuity Proximity updates via [onContinuityAdvert] on any Android phone.
 * Protocol interoperability informed by GPL-3.0 open-source research (PairFree / LibrePods / MagicPodsCore).
 */
object AppleAapCommands {
    const val SERVICE_UUID = "74ec2172-0bad-4d01-8f77-997b2be0722a"
    const val L2CAP_PSM = 0x1001

    val HEADER = byteArrayOf(0x04, 0x00, 0x04, 0x00)

    // Safe handshake / notification frames
    val HANDSHAKE = byteArrayOf(
        0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00,
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
    )
    val FEATURE_FLAGS = HEADER + byteArrayOf(0x4D, 0x00, 0xD7.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
    val NOTIFICATIONS = HEADER + byteArrayOf(0x0F, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())

    const val OP_BATTERY = 0x04
    const val OP_EAR_DETECTION = 0x06
    const val OP_CONTROL = 0x09
    const val OP_NOTIFICATIONS = 0x0F
    const val OP_FEATURE_FLAGS = 0x4D

    const val CTRL_EAR_DETECTION = 0x0A
    const val CTRL_LISTENING_MODE = 0x0D
    const val CTRL_CONVERSATION_AWARENESS = 0x28

    // Strict allow-list: explicitly excludes never_send opcodes (0x10, 0x14, 0x17, 0x1A, 0x30)
    // and never_send controls (0x06, 0x20, 0x36, 0x3A).
    val ALLOWED_OPCODES = setOf(OP_CONTROL, OP_NOTIFICATIONS, OP_FEATURE_FLAGS)
    val ALLOWED_CONTROLS = setOf(CTRL_EAR_DETECTION, CTRL_LISTENING_MODE, CTRL_CONVERSATION_AWARENESS)

    val opcodeGuard = WriteGuard<Int> { it in ALLOWED_OPCODES }
    val controlGuard = WriteGuard<Int> { it in ALLOWED_CONTROLS }

    fun buildControl(controlId: Int, vararg values: Int): ByteArray {
        if (!opcodeGuard.isAllowed(OP_CONTROL) || !controlGuard.isAllowed(controlId)) {
            throw SecurityException("Blocked disallowed Apple AAP control 0x${controlId.toString(16)}")
        }
        val data = ByteArray(5)
        data[0] = controlId.toByte()
        for (i in 0 until minOf(values.size, 4)) {
            data[i + 1] = values[i].toByte()
        }
        return HEADER + byteArrayOf(OP_CONTROL.toByte(), 0x00) + data
    }

    fun parsePacket(bytes: ByteArray): Pair<Int, ByteArray>? {
        if (bytes.size < HEADER.size + 2) return null
        for (i in HEADER.indices) if (bytes[i] != HEADER[i]) return null
        val opcode = (bytes[4].toInt() and 0xFF) or ((bytes[5].toInt() and 0xFF) shl 8)
        return opcode to bytes.copyOfRange(6, bytes.size)
    }
}

class AppleAapDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "Apple AirPods / Beats (AAP)"

    private val ioLock = Any()
    private var rxBuf = ByteArray(0)

    private val supportsAnc = catalogMatch?.hasFeature("anc")
        ?: (deviceName.contains("Pro", ignoreCase = true) ||
            deviceName.contains("Max", ignoreCase = true) ||
            deviceName.contains("ANC", ignoreCase = true) ||
            deviceName.contains("Studio", ignoreCase = true))

    private val supportsAdaptive = (catalogMatch?.hasFeature("anc") ?: supportsAnc) &&
        (deviceName.contains("Pro 2", ignoreCase = true) ||
            deviceName.contains("Pro 3", ignoreCase = true) ||
            deviceName.contains("AirPods 4", ignoreCase = true))

    private val initialBrand = catalogMatch?.brand ?: if (deviceName.contains("Beats", ignoreCase = true)) "Beats" else "Apple"

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = initialBrand,
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            formFactor = catalogMatch?.ui?.formFactor ?: when {
                deviceName.contains("Max", ignoreCase = true) ||
                    deviceName.contains("Solo", ignoreCase = true) ||
                    deviceName.contains("Studio Pro", ignoreCase = true) ||
                    deviceName.contains("Studio3", ignoreCase = true) -> UiFormFactor.OVER_EAR
                deviceName.contains("Flex", ignoreCase = true) ||
                    deviceName.contains("BeatsX", ignoreCase = true) -> UiFormFactor.NECKBAND
                deviceName.contains("Beats", ignoreCase = true) -> UiFormFactor.TWS_COMPACT
                else -> UiFormFactor.TWS_STEM_CASE
            },
            accentHex = catalogMatch?.ui?.accentHex ?: "#E5E5EA",
            capabilities = DeviceCapabilities(
                hasAnc = supportsAnc,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: supportsAnc,
                supportedAncSubModes = if (supportsAdaptive) {
                    listOf(AncSubMode.HIGH, AncSubMode.ADAPTIVE)
                } else {
                    emptyList()
                },
                hasWearDetection = catalogMatch?.hasFeature("in_ear") ?: true,
                hasFindMyBuds = false,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = listOf(
        AppleAapCommands.HANDSHAKE,
        AppleAapCommands.FEATURE_FLAGS,
        AppleAapCommands.NOTIFICATIONS,
    )

    override fun onPoll(): List<ByteArray> = emptyList()

    /** Updates battery and model hint from a passive BLE Continuity Proximity advertisement. */
    fun onContinuityAdvert(manufacturerData: ByteArray): Boolean {
        val advert = AppleContinuityAdvert.parse(manufacturerData) ?: return false
        if (!AppleModelIds.fitsName(advert.modelId, _state.value.deviceName)) return false
        val before = _state.value
        val parsed = advert.toBatteryStatus()
        _state.update { s ->
            s.copy(
                modelName = advert.modelName ?: s.modelName,
                battery = BatteryStatus(
                    left = if (parsed.left.percent != null) parsed.left else s.battery.left,
                    right = if (parsed.right.percent != null) parsed.right else s.battery.right,
                    case = if (parsed.case.percent != null) parsed.case else s.battery.case,
                    single = if (parsed.single.percent != null) parsed.single else s.battery.single,
                ),
                formFactor = if (advert.isHeadphones) UiFormFactor.OVER_EAR else s.formFactor,
            )
        }
        return _state.value != before
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        if (bytes.isEmpty()) return false
        val before = _state.value
        rxBuf = if (rxBuf.size + bytes.size > 4096) bytes.takeLast(4096).toByteArray() else rxBuf + bytes
        val frames = splitAapFrames()
        for (pkt in frames) {
            val (opcode, data) = AppleAapCommands.parsePacket(pkt) ?: continue
            when (opcode) {
                AppleAapCommands.OP_BATTERY -> parseBattery(data)
                AppleAapCommands.OP_EAR_DETECTION -> parseEarDetection(data)
                AppleAapCommands.OP_CONTROL -> parseControl(data)
            }
        }
        _state.value != before
    }

    private fun splitAapFrames(): List<ByteArray> {
        val hdr = AppleAapCommands.HEADER
        val out = mutableListOf<ByteArray>()
        while (rxBuf.size >= hdr.size + 2) {
            val start = findHeader(rxBuf, 0)
            if (start < 0) {
                rxBuf = rxBuf.copyOfRange(maxOf(0, rxBuf.size - (hdr.size - 1)), rxBuf.size)
                break
            }
            if (start > 0) rxBuf = rxBuf.copyOfRange(start, rxBuf.size)
            if (rxBuf.size < hdr.size + 2) break
            val next = findHeader(rxBuf, hdr.size + 2)
            if (next > 0) {
                out += rxBuf.copyOfRange(0, next)
                rxBuf = rxBuf.copyOfRange(next, rxBuf.size)
            } else {
                out += rxBuf
                rxBuf = ByteArray(0)
            }
        }
        return out
    }

    private fun findHeader(buf: ByteArray, from: Int): Int {
        val hdr = AppleAapCommands.HEADER
        if (buf.size < from + hdr.size) return -1
        for (i in from..(buf.size - hdr.size)) {
            if (buf[i] == hdr[0] && buf[i + 1] == hdr[1] && buf[i + 2] == hdr[2] && buf[i + 3] == hdr[3]) {
                return i
            }
        }
        return -1
    }

    private fun parseBattery(data: ByteArray) {
        if (data.isEmpty()) return
        val count = data[0].toInt() and 0xFF
        var left: BatteryUnit? = null
        var right: BatteryUnit? = null
        var caseUnit: BatteryUnit? = null
        var single: BatteryUnit? = null
        for (i in 0 until count) {
            val off = 1 + i * 5
            if (off + 4 >= data.size) break
            val comp = data[off].toInt() and 0xFF
            val level = (data[off + 2].toInt() and 0xFF).takeIf { it in 0..100 }
            val status = data[off + 3].toInt() and 0xFF
            val chg = (status and 0x01) != 0
            val unit = BatteryUnit(level, chg)
            when (comp) {
                0x01 -> single = unit
                0x02 -> right = unit
                0x04 -> left = unit
                0x08 -> caseUnit = unit
            }
        }
        _state.update { s ->
            s.copy(
                battery = BatteryStatus(
                    left = left ?: s.battery.left,
                    right = right ?: s.battery.right,
                    case = caseUnit ?: s.battery.case,
                    single = single ?: s.battery.single,
                ),
            )
        }
    }

    private fun parseEarDetection(data: ByteArray) {
        if (data.size < 2) return
        val p = data[0].toInt() and 0xFF
        val s = data[1].toInt() and 0xFF
        _state.update {
            it.copy(
                leftWorn = p == 0x00,
                rightWorn = s == 0x00,
            )
        }
    }

    private fun parseControl(data: ByteArray) {
        if (data.size < 2) return
        val id = data[0].toInt() and 0xFF
        val value = data[1].toInt() and 0xFF
        when (id) {
            AppleAapCommands.CTRL_LISTENING_MODE -> {
                val (mode, sub) = when (value) {
                    1 -> NoiseMode.OFF to AncSubMode.HIGH
                    2 -> NoiseMode.ANC to AncSubMode.HIGH
                    3 -> NoiseMode.TRANSPARENCY to AncSubMode.HIGH
                    4 -> NoiseMode.ANC to AncSubMode.ADAPTIVE
                    else -> return
                }
                _state.update { it.copy(noiseMode = mode, ancSubMode = sub) }
            }
            AppleAapCommands.CTRL_EAR_DETECTION -> {
                _state.update { it.copy(wearDetection = value == 1) }
            }
        }
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            val targetSub = action.subMode ?: _state.value.ancSubMode
            val wire = when {
                action.mode == NoiseMode.OFF -> 1
                action.mode == NoiseMode.TRANSPARENCY -> 3
                targetSub == AncSubMode.ADAPTIVE -> 4
                else -> 2
            }
            _state.update {
                it.copy(
                    noiseMode = action.mode,
                    ancSubMode = targetSub,
                )
            }
            listOf(AppleAapCommands.buildControl(AppleAapCommands.CTRL_LISTENING_MODE, wire))
        }
        is ProtocolAction.SetWearDetection -> {
            _state.update { it.copy(wearDetection = action.enabled) }
            listOf(
                AppleAapCommands.buildControl(
                    AppleAapCommands.CTRL_EAR_DETECTION,
                    if (action.enabled) 1 else 2,
                ),
            )
        }
        else -> emptyList()
    }
}
