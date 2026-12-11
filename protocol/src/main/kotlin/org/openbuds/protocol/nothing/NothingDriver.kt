// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.nothing

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.AncSubMode
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.BudPlacement
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudDriver
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.EqBand
import org.openbuds.protocol.EqPreset
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.TouchAction
import org.openbuds.protocol.TouchGesture
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.WriteGuard
import org.openbuds.protocol.catalog.ModelSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Nothing / CMF RFCOMM command constants (Nothing X protocol). */
object NothingCommands {
    // Reads (C0xx) -> Reply clears bit 15 (40xx)
    const val GET_PROTOCOL_VERSION = 0xC001
    const val GET_BATTERY = 0xC007
    const val GET_EXTRA_FEATURES = 0xC00E
    const val GET_DEVICE_MODEL = 0xC01C
    const val GET_NOISE_MODE = 0xC01E
    const val GET_EQ_MODE = 0xC01F
    const val GET_LOW_LAG = 0xC041
    const val GET_FIRMWARE = 0xC042
    const val GET_CUSTOM_EQ = 0xC044

    // Writes (F0xx) -> Reply clears bit 15 (70xx)
    const val ACTIVATE = 0xF001
    const val FIND_EARBUDS = 0xF002
    const val SET_EXTRA_FEATURES = 0xF004
    const val SET_NOISE_MODE = 0xF00F
    const val SET_EQ_MODE = 0xF010
    const val SET_LOW_LAG = 0xF040
    const val SET_CUSTOM_EQ = 0xF041

    // Dangerous commands (explicitly blocked by WriteGuard)
    const val FACTORY_RESET = 0xF03D

    // Unsolicited Events (E0xx)
    const val EVENT_BATTERY = 0xE001
    const val EVENT_PLACEMENT = 0xE002
    const val EVENT_NOISE_MODE = 0xE003

    val ALLOWED_WRITES = setOf(
        ACTIVATE,
        FIND_EARBUDS,
        SET_EXTRA_FEATURES,
        SET_NOISE_MODE,
        SET_EQ_MODE,
        SET_LOW_LAG,
        SET_CUSTOM_EQ,
    )

    val DEFAULT_PRESETS = listOf(
        EqPreset(0, "Balanced", listOf(0f, 0f, 0f)),
        EqPreset(1, "Voice", listOf(-2f, 3f, 1f)),
        EqPreset(2, "More Treble", listOf(-1f, 1f, 4f)),
        EqPreset(3, "More Bass", listOf(4f, 0f, -1f)),
        EqPreset(5, "Custom", listOf(0f, 0f, 0f)),
    )
}

/**
 * Driver for CMF by Nothing & Nothing earbuds over RFCOMM (`AEAC4A03-DFF5-498F-843A-34487CF133EB`).
 */
class NothingDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
    private val useCrc: Boolean = !deviceName.equals("Ear (1)", ignoreCase = true),
) : EarbudDriver {

    override val driverName: String = "Nothing/CMF RFCOMM"

    private val ioLock = Any()
    private val parser = NothingParser()
    private val pendingTx = mutableListOf<ByteArray>()
    private var fsn = 0
    private var pollTick = 0
    private var activationSent = false

    private val writeGuard = WriteGuard<NothingFrame> { frame ->
        val cmd = frame.command
        // Allow all C0xx reads and strictly allow-listed F0xx writes
        (cmd and 0xFF00) == 0xC000 || cmd in NothingCommands.ALLOWED_WRITES
    }

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = catalogMatch?.brand
                ?: if (deviceName.contains("cmf", ignoreCase = true)) "CMF by Nothing" else "Nothing",
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = "Nothing SPP v1",
            eqPresets = NothingCommands.DEFAULT_PRESETS,
            customEqBands = listOf(
                EqBand(140, 0f, 0.8f),
                EqBand(980, 0f, 0.7f),
                EqBand(5000, 0f, 0.7f),
            ),
            formFactor = catalogMatch?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
            accentHex = catalogMatch?.ui?.accentHex,
            capabilities = DeviceCapabilities(
                hasAnc = catalogMatch?.hasFeature("anc") ?: true,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: true,
                supportedAncSubModes = if (catalogMatch == null || catalogMatch.hasFeature("anc")) {
                    catalogMatch?.ancSubModes?.takeIf { it.isNotEmpty() } ?: listOf(
                        AncSubMode.HIGH,
                        AncSubMode.MID,
                        AncSubMode.LOW,
                        AncSubMode.ADAPTIVE,
                    )
                } else {
                    emptyList()
                },
                hasLowLatency = catalogMatch?.hasFeature("low_latency") ?: true,
                hasWearDetection = catalogMatch?.hasFeature("in_ear") ?: true,
                hasHardwareEq = catalogMatch?.hasFeature("equalizer") ?: true,
                hasCustomHardwareEq = catalogMatch?.hasFeature("custom_eq") ?: true,
                hasFindMyBuds = catalogMatch?.hasFeature("find_my_buds") ?: true,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    private fun nextFsn(): Int = synchronized(ioLock) {
        fsn.also { fsn = if (fsn + 1 >= 254) 0 else fsn + 1 }
    }

    private fun buildFrame(command: Int, payload: ByteArray = ByteArray(0)): NothingFrame {
        val control = if (useCrc) NothingFrame.CONTROL_SENT else (NothingFrame.CONTROL_SENT and NothingFrame.CRC_BIT.inv())
        return NothingFrame(command = command, payload = payload, control = control, fsn = nextFsn())
    }

    override fun onConnect(): List<ByteArray> = listOf(
        buildFrame(NothingCommands.GET_PROTOCOL_VERSION),
        buildFrame(NothingCommands.GET_DEVICE_MODEL),
        buildFrame(NothingCommands.GET_FIRMWARE),
        buildFrame(NothingCommands.GET_BATTERY),
        buildFrame(NothingCommands.GET_NOISE_MODE, byteArrayOf(0x03)),
        buildFrame(NothingCommands.GET_EQ_MODE),
        buildFrame(NothingCommands.GET_CUSTOM_EQ),
        buildFrame(NothingCommands.GET_EXTRA_FEATURES),
        buildFrame(NothingCommands.GET_LOW_LAG),
    ).filter { writeGuard.isAllowed(it) }.map { it.bytes() }

    override fun onPoll(): List<ByteArray> = buildList {
        val tick = synchronized(ioLock) { ++pollTick }
        add(buildFrame(NothingCommands.GET_BATTERY))
        if (tick % 2 == 0) {
            val caps = _state.value.capabilities
            if (caps.hasAnc || caps.hasTransparency) {
                add(buildFrame(NothingCommands.GET_NOISE_MODE, byteArrayOf(0x03)))
            }
            if (caps.hasLowLatency) add(buildFrame(NothingCommands.GET_LOW_LAG))
            if (caps.hasWearDetection) add(buildFrame(NothingCommands.GET_EXTRA_FEATURES))
            if (caps.hasHardwareEq) add(buildFrame(NothingCommands.GET_EQ_MODE))
        }
    }.filter { writeGuard.isAllowed(it) }.map { it.bytes() }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> {
        val frames = when (action) {
            is ProtocolAction.SetNoiseMode -> {
                val wireMode = when (action.mode) {
                    NoiseMode.OFF -> 5
                    NoiseMode.TRANSPARENCY -> 7
                    NoiseMode.ANC -> when (action.subMode ?: _state.value.ancSubMode) {
                        AncSubMode.HIGH -> 1
                        AncSubMode.MID -> 2
                        AncSubMode.LOW -> 3
                        AncSubMode.ADAPTIVE -> 4
                        AncSubMode.COMFORTABLE -> 6
                    }
                }
                _state.update {
                    it.copy(
                        noiseMode = action.mode,
                        ancSubMode = action.subMode ?: it.ancSubMode,
                    )
                }
                listOf(buildFrame(NothingCommands.SET_NOISE_MODE, byteArrayOf(0x01, wireMode.toByte(), 0x00)))
            }

            is ProtocolAction.SetLowLatency -> {
                _state.update { it.copy(lowLatency = action.enabled) }
                listOf(buildFrame(NothingCommands.SET_LOW_LAG, byteArrayOf(if (action.enabled) 0x01 else 0x02)))
            }

            is ProtocolAction.SetWearDetection -> {
                _state.update { it.copy(wearDetection = action.enabled) }
                listOf(buildFrame(NothingCommands.SET_EXTRA_FEATURES, byteArrayOf(0x01, if (action.enabled) 0x01 else 0x00)))
            }

            is ProtocolAction.SetEqPreset -> {
                val preset = NothingCommands.DEFAULT_PRESETS.firstOrNull { it.id == action.presetId }
                _state.update { st ->
                    val updatedBands = if (preset != null && preset.id != 5 && preset.gainsDb.size == st.customEqBands.size) {
                        st.customEqBands.mapIndexed { idx, band -> band.copy(gainDb = preset.gainsDb[idx]) }
                    } else {
                        st.customEqBands
                    }
                    st.copy(activeEqPresetId = action.presetId, customEqBands = updatedBands)
                }
                listOf(buildFrame(NothingCommands.SET_EQ_MODE, byteArrayOf(action.presetId.toByte(), 0x00)))
            }

            is ProtocolAction.SetCustomEq -> {
                val clamped = action.gainsDb.take(3).map { it.coerceIn(-6f, 6f).roundToInt().toFloat() }
                if (clamped.size == 3) {
                    val bands = _state.value.customEqBands
                    val updatedBands = bands.mapIndexed { idx, band -> band.copy(gainDb = clamped[idx]) }
                    _state.update { it.copy(activeEqPresetId = 5, customEqBands = updatedBands) }
                    listOf(
                        buildFrame(NothingCommands.SET_EQ_MODE, byteArrayOf(0x05, 0x00)),
                        buildFrame(NothingCommands.SET_CUSTOM_EQ, encodeSimpleCustomEq(updatedBands)),
                    )
                } else {
                    emptyList()
                }
            }

            is ProtocolAction.RingEarbuds -> buildList {
                if (action.left || action.right) {
                    if (action.left) add(buildFrame(NothingCommands.FIND_EARBUDS, byteArrayOf(0x02, 0x01)))
                    if (action.right) add(buildFrame(NothingCommands.FIND_EARBUDS, byteArrayOf(0x03, 0x01)))
                } else {
                    add(buildFrame(NothingCommands.FIND_EARBUDS, byteArrayOf(0x02, 0x00)))
                    add(buildFrame(NothingCommands.FIND_EARBUDS, byteArrayOf(0x03, 0x00)))
                }
            }

            ProtocolAction.RefreshBattery -> listOf(buildFrame(NothingCommands.GET_BATTERY))
            ProtocolAction.RefreshAll -> return onConnect()
            is ProtocolAction.SetSpatialAudio,
            is ProtocolAction.SetSpatialHeadTracking,
            is ProtocolAction.SetTouchMapping,
            is ProtocolAction.SetBassWave,
            is ProtocolAction.SetDualConnection,
            -> emptyList()
        }

        return frames.filter { writeGuard.isAllowed(it) }.map { it.bytes() }
    }

    override fun buildReadBack(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> listOf(buildFrame(NothingCommands.GET_NOISE_MODE, byteArrayOf(0x03)))
        is ProtocolAction.SetLowLatency -> listOf(buildFrame(NothingCommands.GET_LOW_LAG))
        is ProtocolAction.SetWearDetection -> listOf(buildFrame(NothingCommands.GET_EXTRA_FEATURES))
        is ProtocolAction.SetEqPreset -> listOf(buildFrame(NothingCommands.GET_EQ_MODE))
        is ProtocolAction.SetCustomEq -> listOf(buildFrame(NothingCommands.GET_CUSTOM_EQ))
        else -> emptyList()
    }.filter { writeGuard.isAllowed(it) }.map { it.bytes() }

    override fun drainPendingTx(): List<ByteArray> = synchronized(ioLock) {
        if (pendingTx.isEmpty()) return@synchronized emptyList()
        val copy = pendingTx.toList()
        pendingTx.clear()
        copy
    }

    override fun onHandshakeTimeout() {
        _state.update { it.copy(capabilities = DeviceCapabilities()) }
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        var changed = false
        for (frame in parser.feed(bytes)) {
            if (!frame.ok) {
                if (frame.responseCode == 2 && !activationSent) {
                    activationSent = true
                    val act = buildFrame(NothingCommands.ACTIVATE)
                    if (writeGuard.isAllowed(act)) pendingTx += act.bytes()
                    pendingTx += onConnect()
                } else {
                    when (frame.originalCommand and 0xFFFF) {
                        0x700F, 0xF00F -> pendingTx += buildFrame(NothingCommands.GET_NOISE_MODE, byteArrayOf(0x03)).bytes()
                        0x7010, 0xF010 -> pendingTx += buildFrame(NothingCommands.GET_EQ_MODE).bytes()
                        0x7040, 0xF040 -> pendingTx += buildFrame(NothingCommands.GET_LOW_LAG).bytes()
                        0x7004, 0xF004 -> pendingTx += buildFrame(NothingCommands.GET_EXTRA_FEATURES).bytes()
                    }
                }
                continue
            }
            val cmd = frame.originalCommand
            val payload = frame.payload
            when (cmd) {
                NothingCommands.GET_DEVICE_MODEL -> if (payload.size >= 2) {
                    val modelId = "%02X%02X".format(payload[1].toInt() and 0xFF, payload[0].toInt() and 0xFF)
                    _state.update { it.copy(modelName = "${it.deviceName} ($modelId)") }
                    changed = true
                }

                NothingCommands.GET_FIRMWARE -> if (payload.isNotEmpty()) {
                    val fw = payload.decodeToString().trim('\u0000', ' ')
                    _state.update { it.copy(firmware = fw) }
                    changed = true
                }

                NothingCommands.GET_BATTERY, NothingCommands.EVENT_BATTERY -> {
                    changed = parseBattery(payload, isFullQuery = cmd == NothingCommands.GET_BATTERY) || changed
                }

                NothingCommands.EVENT_PLACEMENT -> {
                    changed = parsePlacement(payload) || changed
                }

                NothingCommands.GET_NOISE_MODE, NothingCommands.EVENT_NOISE_MODE -> {
                    changed = parseNoise(payload) || changed
                }

                NothingCommands.GET_EQ_MODE -> if (payload.isNotEmpty()) {
                    val mode = payload[0].toInt() and 0xFF
                    _state.update { st ->
                        val preset = NothingCommands.DEFAULT_PRESETS.firstOrNull { it.id == mode }
                        val updatedBands = if (preset != null && mode != 5 && preset.gainsDb.size == st.customEqBands.size) {
                            st.customEqBands.mapIndexed { idx, band -> band.copy(gainDb = preset.gainsDb[idx]) }
                        } else {
                            st.customEqBands
                        }
                        st.copy(activeEqPresetId = mode, customEqBands = updatedBands)
                    }
                    changed = true
                }

                NothingCommands.GET_CUSTOM_EQ -> {
                    changed = parseCustomEq(payload) || changed
                }

                NothingCommands.GET_LOW_LAG -> if (payload.isNotEmpty()) {
                    val enabled = (payload[0].toInt() and 0xFF) == 1
                    _state.update { it.copy(lowLatency = enabled) }
                    changed = true
                }

                NothingCommands.GET_EXTRA_FEATURES -> if (payload.size >= 2) {
                    val wear = (payload[1].toInt() and 0xFF) == 1
                    _state.update { it.copy(wearDetection = wear) }
                    changed = true
                }
            }
        }
        changed
    }

    private fun parsePlacement(payload: ByteArray): Boolean {
        if (payload.isEmpty()) return false
        val count = payload[0].toInt() and 0xFF
        if (payload.size < 1 + count * 2) return false
        var caseOpen: Boolean? = null
        for (i in 0 until count) {
            val part = payload[1 + i * 2].toInt() and 0xFF
            val raw = payload[2 + i * 2].toInt() and 0xFF
            if (part == 4) {
                caseOpen = (raw and 0x02) != 0
            }
        }
        var updated = false
        _state.update { st ->
            var left = st.battery.left
            var right = st.battery.right
            var leftWorn = st.leftWorn
            var rightWorn = st.rightWorn
            for (i in 0 until count) {
                val part = payload[1 + i * 2].toInt() and 0xFF
                val raw = payload[2 + i * 2].toInt() and 0xFF
                val stateBits = raw and 0x07
                val placement = when (stateBits) {
                    1 -> if (caseOpen == false) BudPlacement.IN_CLOSED_CASE else BudPlacement.IN_OPEN_CASE
                    2 -> BudPlacement.OUT_OF_EAR
                    4 -> BudPlacement.IN_EAR
                    else -> null
                } ?: continue
                val worn = placement == BudPlacement.IN_EAR
                val stillCharging = if (placement == BudPlacement.IN_EAR || placement == BudPlacement.OUT_OF_EAR) {
                    false
                } else {
                    null
                }
                when (part) {
                    2 -> {
                        left = left.copy(
                            charging = stillCharging ?: left.charging,
                            placement = placement,
                        )
                        leftWorn = worn
                        updated = true
                    }
                    3 -> {
                        right = right.copy(
                            charging = stillCharging ?: right.charging,
                            placement = placement,
                        )
                        rightWorn = worn
                        updated = true
                    }
                }
            }
            if (!updated) st
            else st.copy(
                leftWorn = leftWorn,
                rightWorn = rightWorn,
                battery = st.battery.copy(left = left, right = right),
            )
        }
        return updated
    }

    private fun parseBattery(payload: ByteArray, isFullQuery: Boolean): Boolean {
        if (payload.isEmpty()) return false
        val count = payload[0].toInt() and 0xFF
        if (payload.size < 1 + count * 2) return false
        _state.update { st ->
            var left = st.battery.left
            var right = st.battery.right
            var case = st.battery.case
            var single = st.battery.single
            var sawLeft = false
            var sawRight = false
            for (i in 0 until count) {
                val part = payload[1 + i * 2].toInt() and 0xFF
                val raw = payload[2 + i * 2].toInt() and 0xFF
                val level = (raw and 0x7F).takeIf { it in 0..100 }
                val charging = level != null && (raw and 0x80) != 0
                val prevPlacement = when (part) {
                    2 -> st.battery.left.placement
                    3 -> st.battery.right.placement
                    else -> BudPlacement.UNKNOWN
                }
                val placement = when {
                    charging -> BudPlacement.IN_OPEN_CASE
                    level == null -> BudPlacement.DISCONNECTED
                    prevPlacement != BudPlacement.DISCONNECTED -> prevPlacement
                    else -> BudPlacement.UNKNOWN
                }
                val unit = BatteryUnit(level, charging, placement)
                when (part) {
                    2 -> {
                        left = unit
                        sawLeft = true
                    }
                    3 -> {
                        right = unit
                        sawRight = true
                    }
                    4 -> case = unit
                    6 -> single = unit
                }
            }
            if (isFullQuery && (sawLeft xor sawRight)) {
                val offline = BatteryUnit(percent = null, charging = false, placement = BudPlacement.DISCONNECTED)
                if (!sawLeft) left = offline
                if (!sawRight) right = offline
            }
            st.copy(battery = BatteryStatus(left = left, right = right, case = case, single = single))
        }
        return true
    }

    private fun parseCustomEq(payload: ByteArray): Boolean {
        if (payload.size < 5) return false
        val count = payload[0].toInt() and 0xFF
        if (count == 0 || payload.size < 5 + count * 13) return false
        val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(5) // skip count (1B) + totalGain (4B)
        val parsed = ArrayList<Pair<Int, EqBand>>(count)
        for (i in 0 until count) {
            val type = buf.get().toInt() and 0xFF
            val gain = buf.float
            val freq = buf.float
            val q = buf.float
            if (!gain.isFinite() || !freq.isFinite() || !q.isFinite()) return false
            parsed += type to EqBand(freqHz = freq.roundToInt().coerceAtLeast(1), gainDb = gain.coerceIn(-6f, 6f), q = q)
        }
        // Sort by frequency ascending so bass (140Hz), mid (980Hz), treble (5000Hz) stay ordered
        val ordered = parsed.sortedBy { it.second.freqHz }.map { it.second }
        _state.update { it.copy(customEqBands = ordered) }
        return true
    }

    private fun parseNoise(payload: ByteArray): Boolean {
        if (payload.size < 3) return false
        var mode: NoiseMode? = null
        var subMode: AncSubMode? = null
        var i = 0
        while (i + 2 < payload.size) {
            val group = payload[i].toInt() and 0xFF
            val value = payload[i + 1].toInt() and 0xFF
            if (group == 1) {
                mode = when (value) {
                    5 -> NoiseMode.OFF
                    7 -> NoiseMode.TRANSPARENCY
                    else -> NoiseMode.ANC
                }
                subMode = when (value) {
                    1 -> AncSubMode.HIGH
                    2 -> AncSubMode.MID
                    3 -> AncSubMode.LOW
                    4, 8 -> AncSubMode.ADAPTIVE
                    6 -> AncSubMode.COMFORTABLE
                    else -> null
                }
            }
            i += 3
        }
        if (mode == null) return false
        _state.update { it.copy(noiseMode = mode, ancSubMode = subMode ?: it.ancSubMode) }
        return true
    }

    private fun encodeSimpleCustomEq(bands: List<EqBand>): ByteArray {
        // Count (1B) + totalGain (4B float) + 3 * (type 1B + gain 4B + freq 4B + Q 4B) + 9 trailing zeros
        val maxGain = bands.maxOfOrNull { it.gainDb } ?: 0f
        val totalGain = if (maxGain > 0f) -maxGain else 0f
        val buf = ByteBuffer.allocate(1 + 4 + 3 * 13 + 9).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(3.toByte())
        buf.putFloat(totalGain)
        // Nothing X order: Peak (mid, type 1), High shelf (treble, type 2), Low shelf (bass, type 0)
        val order = listOf(1 to bands[1], 2 to bands[2], 0 to bands[0])
        for ((type, band) in order) {
            buf.put(type.toByte())
            buf.putFloat(band.gainDb)
            buf.putFloat(band.freqHz.toFloat())
            buf.putFloat(band.q)
        }
        repeat(9) { buf.put(0) }
        return buf.array()
    }

    /** Exposed for unit tests to verify dangerous commands are rejected. */
    internal fun isRawCommandAllowed(command: Int, payload: ByteArray = ByteArray(0)): Boolean =
        writeGuard.isAllowed(buildFrame(command, payload))
}
