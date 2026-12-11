// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.jabra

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
import org.openbuds.protocol.EqBand
import org.openbuds.protocol.EqPreset
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.TouchAction
import org.openbuds.protocol.TouchGesture
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.WriteGuard
import org.openbuds.protocol.catalog.ModelSpec
import kotlin.math.roundToInt

object JabraGnpCommands {
    const val MAIN_IDENT = 0x02
    const val MAIN_DEVICE = 0x0D
    const val MAIN_STATUS = 0x12
    const val MAIN_CONFIG = 0x13
    const val MAIN_ERROR = 0xFF

    const val IDENT_PID = 0x11
    const val IDENT_FIRMWARE = 0x03
    const val STATUS_BATTERY = 0x02
    const val SUB_DEVICE_EVENT = 0x4C
    const val DEVICE_EVENT_ERROR = 0x04
    const val GNP_STATUS_PENDING_ACK = 0x89

    const val CONFIG_EQ = 0x7D
    const val CONFIG_EQ_ENABLE = 0x7E
    const val CONFIG_AUTO_PAUSE = 0x8E
    const val CONFIG_ON_HEAD = 0x92
    const val CONFIG_USER_BUTTONS = 0x9A
    const val CONFIG_AMBIENCE = 0xBE
    const val CONFIG_SPATIAL = 0xE4

    const val DEST_DSP = 8

    // Ambience sub-selectors (GNP replies omit selector, so correlate via sequence byte)
    const val SEL_SUPPORTED = 0x00
    const val SEL_MODE = 0x01
    const val SEL_HT_LEVEL = 0x02
    const val SEL_ANC_LEVEL = 0x03

    // Explicitly allowed main/sub pairs (blocks DFU/upgrade/factory reset)
    val ALLOWED_PAIRS = setOf(
        (MAIN_IDENT shl 8) or IDENT_PID,
        (MAIN_IDENT shl 8) or IDENT_FIRMWARE,
        (MAIN_STATUS shl 8) or STATUS_BATTERY,
        (MAIN_CONFIG shl 8) or CONFIG_AMBIENCE,
        (MAIN_CONFIG shl 8) or CONFIG_EQ,
        (MAIN_CONFIG shl 8) or CONFIG_EQ_ENABLE,
        (MAIN_CONFIG shl 8) or CONFIG_AUTO_PAUSE,
        (MAIN_CONFIG shl 8) or CONFIG_ON_HEAD,
        (MAIN_CONFIG shl 8) or CONFIG_USER_BUTTONS,
        (MAIN_CONFIG shl 8) or CONFIG_SPATIAL,
    )

    val PRESETS = listOf(
        EqPreset(0, "Jabra Default", listOf(0f, 0f, 0f, 0f, 0f)),
        EqPreset(1, "Voice", listOf(-3.6f, 0f, 0f, 1.0f, -1.2f)),
        EqPreset(2, "Bass Boost", listOf(3.6f, -2.0f, 0f, 0f, 0f)),
        EqPreset(3, "Treble Boost", listOf(-1.2f, -2.0f, 0f, 2.0f, 2.4f)),
        EqPreset(4, "Smooth", listOf(0f, 2.0f, 0f, -2.0f, 0f)),
        EqPreset(5, "Energize", listOf(2.4f, 0f, -2.0f, -1.0f, 1.8f)),
    )

    /** Verified Jabra GNP Product IDs -> official model names (so renamed headsets still resolve). */
    val PID_TO_MODEL: Map<Int, String> = mapOf(
        11846 to "Jabra Elite 10",
        11865 to "Jabra Elite 10 Gen 2",
        11847 to "Jabra Elite 8 Active",
        11866 to "Jabra Elite 8 Active Gen 2",
        9439 to "Jabra Elite 7 Pro",
        9447 to "Jabra Elite 7 Active",
        9494 to "Jabra Elite 7 Sport",
        9421 to "Jabra Elite 85t",
        9383 to "Jabra Elite 75t",
        9420 to "Jabra Elite Active 75t",
        9342 to "Jabra Elite 65t",
        9353 to "Jabra Elite Active 65t",
        9355 to "Jabra Elite 85h",
        9381 to "Jabra Elite 45h",
        9347 to "Jabra Elite 45e",
        9362 to "Jabra Elite Active 45e",
        13655 to "Jabra Elite 65e",
        9483 to "Jabra Evolve2 Buds",
        9484 to "Jabra Evolve2 Buds",
        9401 to "Jabra Evolve2 85",
        9403 to "Jabra Evolve2 85",
        9433 to "Jabra Evolve2 75",
        9435 to "Jabra Evolve2 75",
    )

    val SUPPORTED_GESTURES: List<TouchGesture> = listOf(
        TouchGesture.SINGLE_LEFT,
        TouchGesture.DOUBLE_LEFT,
        TouchGesture.TRIPLE_LEFT,
        TouchGesture.SINGLE_RIGHT,
        TouchGesture.DOUBLE_RIGHT,
        TouchGesture.TRIPLE_RIGHT,
    )

    val SUPPORTED_ACTIONS: List<TouchAction> = listOf(
        TouchAction.NONE,
        TouchAction.PLAY_PAUSE,
        TouchAction.NEXT_TRACK,
        TouchAction.PREV_TRACK,
        TouchAction.VOICE_ASSISTANT,
        TouchAction.NOISE_CONTROL,
    )
}

/**
 * Driver for Jabra Sound+ GNP devices (Elite 10, Elite 8 Active, Elite 7 Pro/Active, 85t, 75t, Evolve2).
 * Supports L/R/Case battery, ANC/HearThrough levels, 5-band hardware EQ + presets,
 * Spatial Sound (`13/E4`), In-Ear Detection (`13/92` + `13/8E`), and MyControls (`13/9A`).
 */
class JabraGnpDriver(
    deviceName: String,
    modelSpec: ModelSpec? = null,
) : EarbudDriver {
    override val driverName: String = "Jabra GNP"

    private data class EqCalibration(
        val maxQuarterDb: List<Int> = listOf(24, 24, 24, 24, 24),
        val freqTimes3: List<Int> = listOf(180, 750, 3000, 12000, 48000),
        val qTimes4096: List<Int> = listOf(4096, 4096, 4096, 4096, 4096),
    )

    private val ioLock = Any()
    private val parser = JabraGnpParser()
    private var seq = 1
    private var pollTick = 0
    private var lastKnownLocalIsLeft: Boolean? = null
    private val pendingAmbienceSelectors = HashMap<Int, Int>()
    private val pendingButtonQueries = HashMap<Int, TouchGesture>()
    private val pendingRequests = HashMap<Int, Pair<Int, Int>>()
    private val pendingTx = ArrayList<ByteArray>()
    private var spatialMaskBytes: ByteArray? = null
    private var pendingSpatialVerify: Boolean? = null
    private var pendingHeadTrackingVerify: Boolean? = null
    private var lastSpatialWriteWasPendingAck: Boolean = false
    private var spatialWriteRejected: Boolean = false
    @Volatile
    private var eqCal = EqCalibration()

    private val writeGuard = WriteGuard<JabraGnpPacket> { pkt ->
        val sub = pkt.sub ?: return@WriteGuard false
        val key = (pkt.main shl 8) or sub
        pkt.attribute in setOf(JabraGnpPacket.ATTR_READ, JabraGnpPacket.ATTR_WRITE) &&
            key in JabraGnpCommands.ALLOWED_PAIRS
    }

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "Jabra",
            modelName = modelSpec?.modelName ?: deviceName,
            protocolName = "Jabra GNP",
            eqPresets = JabraGnpCommands.PRESETS,
            activeEqPresetId = 0,
            customEqBands = listOf(60, 250, 1000, 4000, 16000).map { EqBand(it, 0f) },
            formFactor = modelSpec?.ui?.formFactor ?: UiFormFactor.TWS_COMPACT,
            accentHex = modelSpec?.ui?.accentHex ?: "#FFE600",
            capabilities = DeviceCapabilities(
                hasAnc = modelSpec?.hasFeature("anc") ?: true,
                hasTransparency = modelSpec?.hasFeature("ambient") ?: true,
                maxAncLevel = if (modelSpec?.hasFeature("anc") != false) 5 else 0,
                maxTransparencyLevel = if (modelSpec?.hasFeature("ambient") != false) 5 else 0,
                hasWearDetection = modelSpec?.hasFeature("in_ear") ?: true,
                hasSpatialAudio = modelSpec?.hasFeature("spatial_audio") ?: true,
                hasSpatialHeadTracking = modelSpec?.hasFeature("spatial_head_tracking") ?: false,
                hasTouchCustomization = modelSpec?.hasFeature("touch_customization") ?: true,
                supportedTouchGestures = JabraGnpCommands.SUPPORTED_GESTURES,
                supportedTouchActions = JabraGnpCommands.SUPPORTED_ACTIONS,
                hasHardwareEq = modelSpec?.hasFeature("equalizer") ?: true,
                hasCustomHardwareEq = modelSpec?.hasFeature("custom_eq") ?: true,
                hasFindMyBuds = false,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    private fun nextSeq(): Int = synchronized(ioLock) {
        seq.also { seq = (seq + 1) and 0xFF }
    }

    private fun read(main: Int, vararg payload: Int, destination: Int = JabraGnpPacket.DEST_HEADSET): JabraGnpPacket {
        val s = nextSeq()
        synchronized(ioLock) {
            payload.firstOrNull()?.let { sub ->
                pendingRequests[s] = main to (sub and 0xFF)
            }
            if (main == JabraGnpCommands.MAIN_CONFIG && payload.size >= 2 && payload[0] == JabraGnpCommands.CONFIG_AMBIENCE) {
                pendingAmbienceSelectors[s] = payload[1]
            }
            if (main == JabraGnpCommands.MAIN_CONFIG && payload.size >= 4 && payload[0] == JabraGnpCommands.CONFIG_USER_BUTTONS) {
                val side = payload[2]
                val tap = payload[3]
                WIRE_TO_GESTURE[side to tap]?.let { pendingButtonQueries[s] = it }
            }
        }
        return JabraGnpPacket(
            destination = destination,
            source = JabraGnpPacket.SRC_PHONE,
            sequence = s,
            attribute = JabraGnpPacket.ATTR_READ,
            main = main,
            payload = ByteArray(payload.size) { payload[it].toByte() },
        )
    }

    private fun write(main: Int, vararg payload: Int, destination: Int = JabraGnpPacket.DEST_HEADSET): JabraGnpPacket {
        val s = nextSeq()
        synchronized(ioLock) {
            payload.firstOrNull()?.let { sub ->
                pendingRequests[s] = main to (sub and 0xFF)
            }
        }
        return JabraGnpPacket(
            destination = destination,
            source = JabraGnpPacket.SRC_PHONE,
            sequence = s,
            attribute = JabraGnpPacket.ATTR_WRITE,
            main = main,
            payload = ByteArray(payload.size) { payload[it].toByte() },
        )
    }

    override fun onConnect(): List<ByteArray> = buildList {
        add(read(JabraGnpCommands.MAIN_IDENT, JabraGnpCommands.IDENT_PID))
        add(read(JabraGnpCommands.MAIN_IDENT, JabraGnpCommands.IDENT_FIRMWARE))
        add(read(JabraGnpCommands.MAIN_STATUS, JabraGnpCommands.STATUS_BATTERY))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_SUPPORTED))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_MODE))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_ANC_LEVEL))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_HT_LEVEL))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_EQ, 0x00))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_SPATIAL))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_ON_HEAD, destination = JabraGnpCommands.DEST_DSP))
        add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AUTO_PAUSE, 0x00))
        for ((side, tap) in GESTURE_TO_WIRE.values) {
            add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_USER_BUTTONS, 0x00, side, tap))
        }
    }.filter { writeGuard.isAllowed(it) }.map { it.bytes() }

    override fun onPoll(): List<ByteArray> = buildList {
        val tick = synchronized(ioLock) { ++pollTick }
        add(read(JabraGnpCommands.MAIN_STATUS, JabraGnpCommands.STATUS_BATTERY))
        if (tick % 2 == 0) {
            val caps = _state.value.capabilities
            if (caps.hasAnc || caps.hasTransparency) {
                add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_MODE))
                if (caps.maxAncLevel > 0) {
                    add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_ANC_LEVEL))
                }
                if (caps.maxTransparencyLevel > 0) {
                    add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_HT_LEVEL))
                }
            }
            val pollSpatial = synchronized(ioLock) {
                !spatialWriteRejected &&
                    caps.hasSpatialAudio &&
                    pendingSpatialVerify == null &&
                    pendingHeadTrackingVerify == null
            }
            if (pollSpatial) {
                add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_SPATIAL))
            }
            if (caps.hasWearDetection) {
                add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AUTO_PAUSE, 0x00))
            }
        }
        if (tick % 6 == 0 && _state.value.capabilities.hasHardwareEq) {
            add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_EQ, 0x00))
        }
    }.filter { writeGuard.isAllowed(it) }.map { it.bytes() }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> {
        val packets = when (action) {
            is ProtocolAction.SetNoiseMode -> {
                val modeByte = when (action.mode) {
                    NoiseMode.OFF -> 0x01
                    NoiseMode.TRANSPARENCY -> 0x02
                    NoiseMode.ANC -> 0x04
                }
                _state.update { st ->
                    st.copy(
                        noiseMode = action.mode,
                        ancLevel = if (action.mode == NoiseMode.ANC && action.level != null) action.level else st.ancLevel,
                        transparencyLevel = if (action.mode == NoiseMode.TRANSPARENCY && action.level != null) action.level else st.transparencyLevel,
                    )
                }
                buildList {
                    add(write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_MODE, modeByte))
                    if (action.level != null) {
                        val sel = if (action.mode == NoiseMode.TRANSPARENCY) JabraGnpCommands.SEL_HT_LEVEL else JabraGnpCommands.SEL_ANC_LEVEL
                        add(write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, sel, action.level.coerceIn(0, 10)))
                    }
                }
            }

            is ProtocolAction.SetSpatialAudio -> {
                val (rejectedOrDisabled, cur3) = synchronized(ioLock) {
                    if (spatialWriteRejected || !_state.value.capabilities.hasSpatialAudio) {
                        true to null
                    } else {
                        pendingSpatialVerify = action.enabled
                        lastSpatialWriteWasPendingAck = false
                        false to spatialMaskBytes
                    }
                }
                if (rejectedOrDisabled) {
                    _state.update { it.copy(spatialAudio = false) }
                    emptyList()
                } else if (cur3 != null) {
                    val cur0 = cur3[0].toInt() and 0xFF
                    val cur1 = cur3[1].toInt() and 0xFF
                    val cur2 = cur3[2].toInt() and 0xFF
                    val nextMask = if (action.enabled) (cur1 or 0x01) else (cur1 and 0x01.inv())
                    synchronized(ioLock) {
                        spatialMaskBytes = byteArrayOf(nextMask.toByte(), nextMask.toByte(), cur2.toByte())
                    }
                    _state.update {
                        it.copy(
                            spatialAudio = action.enabled,
                            spatialHeadTracking = (nextMask and 0x02) != 0,
                        )
                    }
                    listOf(write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_SPATIAL, cur0, nextMask, cur2))
                } else {
                    _state.update { it.copy(spatialAudio = action.enabled) }
                    // Legacy 1-byte GNP format: 0x02 = Spatial Sound for Media, 0x00 = Off
                    listOf(write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_SPATIAL, if (action.enabled) 0x02 else 0x00))
                }
            }

            is ProtocolAction.SetSpatialHeadTracking -> {
                val cur3 = synchronized(ioLock) {
                    if (spatialWriteRejected ||
                        !_state.value.capabilities.hasSpatialAudio ||
                        !_state.value.capabilities.hasSpatialHeadTracking
                    ) {
                        null
                    } else {
                        val bytes = spatialMaskBytes
                        if (bytes != null) {
                            pendingHeadTrackingVerify = action.enabled
                            lastSpatialWriteWasPendingAck = false
                        }
                        bytes
                    }
                } ?: return emptyList()
                val cur0 = cur3[0].toInt() and 0xFF
                val cur1 = cur3[1].toInt() and 0xFF
                val cur2 = cur3[2].toInt() and 0xFF
                val nextMask = if (action.enabled) (cur1 or 0x02) else (cur1 and 0x02.inv())
                synchronized(ioLock) {
                    spatialMaskBytes = byteArrayOf(nextMask.toByte(), nextMask.toByte(), cur2.toByte())
                }
                _state.update { it.copy(spatialHeadTracking = action.enabled) }
                listOf(write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_SPATIAL, cur0, nextMask, cur2))
            }

            is ProtocolAction.SetWearDetection -> {
                _state.update { it.copy(wearDetection = action.enabled) }
                val flag = if (action.enabled) 0x01 else 0x00
                listOf(
                    write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_ON_HEAD, flag, destination = JabraGnpCommands.DEST_DSP),
                    write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AUTO_PAUSE, 0x00, flag),
                )
            }

            is ProtocolAction.SetTouchMapping -> {
                val target = GESTURE_TO_WIRE[action.gesture] ?: return emptyList()
                val actionByte = ACTION_TO_WIRE[action.action] ?: return emptyList()
                _state.update { st -> st.copy(touchMappings = st.touchMappings + (action.gesture to action.action)) }
                listOf(
                    write(
                        JabraGnpCommands.MAIN_CONFIG,
                        JabraGnpCommands.CONFIG_USER_BUTTONS,
                        0x00, // Music context
                        target.first,
                        target.second,
                        actionByte,
                    ),
                )
            }

            is ProtocolAction.SetEqPreset -> {
                val preset = JabraGnpCommands.PRESETS.firstOrNull { it.id == action.presetId }
                if (preset != null) {
                    _state.update { st ->
                        st.copy(
                            activeEqPresetId = preset.id,
                            customEqBands = st.customEqBands.mapIndexed { idx, band ->
                                band.copy(gainDb = preset.gainsDb.getOrElse(idx) { band.gainDb })
                            },
                        )
                    }
                    listOfNotNull(
                        write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_EQ_ENABLE, 0x01),
                        buildGnpEqWrite(preset.gainsDb),
                    )
                } else {
                    emptyList()
                }
            }

            is ProtocolAction.SetCustomEq -> {
                _state.update { st ->
                    st.copy(
                        activeEqPresetId = null,
                        customEqBands = st.customEqBands.mapIndexed { idx, band ->
                            band.copy(gainDb = action.gainsDb.getOrElse(idx) { band.gainDb })
                        },
                    )
                }
                listOfNotNull(
                    write(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_EQ_ENABLE, 0x01),
                    buildGnpEqWrite(action.gainsDb),
                )
            }

            ProtocolAction.RefreshBattery -> listOf(read(JabraGnpCommands.MAIN_STATUS, JabraGnpCommands.STATUS_BATTERY))
            ProtocolAction.RefreshAll -> return onConnect()
            else -> emptyList()
        }
        return packets.filter { writeGuard.isAllowed(it) }.map { it.bytes() }
    }

    override fun buildReadBack(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> buildList {
            add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_MODE).bytes())
            if (action.level != null) {
                val sel = if (action.mode == NoiseMode.TRANSPARENCY) JabraGnpCommands.SEL_HT_LEVEL else JabraGnpCommands.SEL_ANC_LEVEL
                add(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, sel).bytes())
            }
        }
        is ProtocolAction.SetSpatialAudio,
        is ProtocolAction.SetSpatialHeadTracking,
        -> if (synchronized(ioLock) { spatialWriteRejected || !_state.value.capabilities.hasSpatialAudio }) {
            emptyList()
        } else {
            listOf(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_SPATIAL).bytes())
        }
        is ProtocolAction.SetWearDetection -> listOf(
            read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_ON_HEAD, destination = JabraGnpCommands.DEST_DSP).bytes(),
        )
        is ProtocolAction.SetTouchMapping -> {
            val target = GESTURE_TO_WIRE[action.gesture] ?: return emptyList()
            listOf(read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_USER_BUTTONS, 0x00, target.first, target.second).bytes())
        }
        else -> emptyList()
    }

    override fun drainPendingTx(): List<ByteArray> = synchronized(ioLock) {
        if (pendingTx.isEmpty()) emptyList() else pendingTx.toList().also { pendingTx.clear() }
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        var changed = false
        for (pkt in parser.feed(bytes)) {
            if (pkt.attribute != JabraGnpPacket.ATTR_REPLY && pkt.attribute != JabraGnpPacket.ATTR_EVENT) continue
            val pendingTarget = if (pkt.attribute == JabraGnpPacket.ATTR_REPLY) {
                pendingRequests.remove(pkt.sequence)
            } else {
                null
            }
            if (pkt.main == JabraGnpCommands.MAIN_ERROR) {
                val statusCode = pkt.payload.getOrNull(3)?.toInt()?.and(0xFF)
                val isSpatialTarget = pendingTarget == (JabraGnpCommands.MAIN_CONFIG to JabraGnpCommands.CONFIG_SPATIAL) ||
                    (pkt.payload.size >= 5 &&
                        (pkt.payload[4].toInt() and 0xFF) == JabraGnpCommands.MAIN_CONFIG &&
                        (pendingSpatialVerify != null || pendingHeadTrackingVerify != null))
                if (isSpatialTarget) {
                    // Elite 10 FW 4.6.0 returns 0xFF [04 09 seq 89 13] + 0D/4C [04 E4] as a write-accepted ACK
                    // on 3-byte 13/E4 writes, whereas unsupported/invalid writes return 0x87.
                    if (statusCode == JabraGnpCommands.GNP_STATUS_PENDING_ACK) {
                        lastSpatialWriteWasPendingAck = true
                    } else {
                        changed = disableSpatialAudio() || changed
                    }
                }
                continue
            }
            val sub = pkt.sub ?: continue
            val body = pkt.body
            when ((pkt.main shl 8) or sub) {
                (JabraGnpCommands.MAIN_DEVICE shl 8) or JabraGnpCommands.SUB_DEVICE_EVENT -> {
                    if (body.size == 2 && (body[0].toInt() and 0xFF) == JabraGnpCommands.DEVICE_EVENT_ERROR) {
                        when (body[1].toInt() and 0xFF) {
                            JabraGnpCommands.CONFIG_SPATIAL -> {
                                if (spatialMaskBytes != null || lastSpatialWriteWasPendingAck) {
                                    lastSpatialWriteWasPendingAck = false
                                    if (pendingSpatialVerify == null && pendingHeadTrackingVerify == null) {
                                        val refreshPkt = read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_SPATIAL)
                                        if (writeGuard.isAllowed(refreshPkt)) pendingTx += refreshPkt.bytes()
                                    }
                                } else {
                                    changed = disableSpatialAudio() || changed
                                }
                            }
                            JabraGnpCommands.CONFIG_AMBIENCE -> {
                                listOf(
                                    read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_MODE),
                                    read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_ANC_LEVEL),
                                    read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE, JabraGnpCommands.SEL_HT_LEVEL),
                                ).filter { writeGuard.isAllowed(it) }.forEach { pendingTx += it.bytes() }
                            }
                            JabraGnpCommands.CONFIG_EQ -> {
                                val pktEq = read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_EQ, 0x00)
                                if (writeGuard.isAllowed(pktEq)) pendingTx += pktEq.bytes()
                            }
                            JabraGnpCommands.CONFIG_AUTO_PAUSE -> {
                                val pktAp = read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AUTO_PAUSE, 0x00)
                                if (writeGuard.isAllowed(pktAp)) pendingTx += pktAp.bytes()
                            }
                            JabraGnpCommands.CONFIG_ON_HEAD -> {
                                val pktOh = read(JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_ON_HEAD, destination = JabraGnpCommands.DEST_DSP)
                                if (writeGuard.isAllowed(pktOh)) pendingTx += pktOh.bytes()
                            }
                        }
                    }
                }

                (JabraGnpCommands.MAIN_IDENT shl 8) or JabraGnpCommands.IDENT_PID -> if (body.size >= 2) {
                    val pid = (body[0].toInt() and 0xFF) or ((body[1].toInt() and 0xFF) shl 8)
                    val resolvedName = JabraGnpCommands.PID_TO_MODEL[pid] ?: _state.value.deviceName
                    _state.update { it.copy(modelName = "$resolvedName (PID $pid)") }
                    changed = true
                }

                (JabraGnpCommands.MAIN_IDENT shl 8) or JabraGnpCommands.IDENT_FIRMWARE -> if (body.size >= 2) {
                    val len = (body[0].toInt() and 0xFF).coerceAtMost(body.size - 1)
                    val fw = body.copyOfRange(1, 1 + len).decodeToString().trim('\u0000')
                    _state.update { it.copy(firmware = fw) }
                    changed = true
                }

                (JabraGnpCommands.MAIN_STATUS shl 8) or JabraGnpCommands.STATUS_BATTERY -> if (body.size >= 2) {
                    _state.update { it.copy(battery = parseGnpBattery(body, it.battery)) }
                    changed = true
                }

                (JabraGnpCommands.MAIN_CONFIG shl 8) or JabraGnpCommands.CONFIG_EQ -> {
                    if (parseGnpEq(body)) changed = true
                }

                (JabraGnpCommands.MAIN_CONFIG shl 8) or JabraGnpCommands.CONFIG_SPATIAL -> if (body.isNotEmpty()) {
                    if (body.size >= 3) {
                        // Elite 10 / 8 Active 3-byte Spatial bitfield [b0, b1, b2]:
                        // bit 0 (0x01) = Spatial Sound ON/OFF, bit 1 (0x02) = Head Tracking ON/OFF
                        val b0 = body[0].toInt() and 0xFF
                        val b1 = body[1].toInt() and 0xFF
                        val b2 = body[2].toInt() and 0xFF
                        val on = (b1 and 0x01) != 0
                        val htOn = (b1 and 0x02) != 0
                        val expSpatial = pendingSpatialVerify
                        val expHt = pendingHeadTrackingVerify
                        pendingSpatialVerify = null
                        pendingHeadTrackingVerify = null
                        lastSpatialWriteWasPendingAck = false
                        if ((expSpatial != null && on != expSpatial) || (expHt != null && htOn != expHt)) {
                            changed = disableSpatialAudio() || changed
                        } else if (!spatialWriteRejected) {
                            spatialMaskBytes = byteArrayOf(b0.toByte(), b1.toByte(), b2.toByte())
                            _state.update {
                                it.copy(
                                    spatialAudio = on,
                                    spatialHeadTracking = htOn,
                                    capabilities = it.capabilities.copy(
                                        hasSpatialAudio = true,
                                        hasSpatialHeadTracking = true,
                                    ),
                                )
                            }
                            changed = true
                        }
                    } else {
                        val singleByteCode = if (body.size == 1) (body[0].toInt() and 0xFF).takeIf { it in 0..2 } else null
                        if (singleByteCode != null) {
                            val on = singleByteCode != 0
                            val expected = pendingSpatialVerify
                            pendingSpatialVerify = null
                            pendingHeadTrackingVerify = null
                            if (expected != null && on != expected) {
                                changed = disableSpatialAudio() || changed
                            } else if (!spatialWriteRejected) {
                                _state.update {
                                    it.copy(
                                        spatialAudio = on,
                                        spatialHeadTracking = false,
                                        capabilities = it.capabilities.copy(
                                            hasSpatialAudio = true,
                                            hasSpatialHeadTracking = false,
                                        ),
                                    )
                                }
                                changed = true
                            }
                        } else {
                            changed = disableSpatialAudio() || changed
                        }
                    }
                }

                (JabraGnpCommands.MAIN_CONFIG shl 8) or JabraGnpCommands.CONFIG_ON_HEAD -> if (body.isNotEmpty()) {
                    _state.update { it.copy(wearDetection = (body[0].toInt() and 0xFF) == 1) }
                    changed = true
                }

                (JabraGnpCommands.MAIN_CONFIG shl 8) or JabraGnpCommands.CONFIG_AUTO_PAUSE -> if (body.isNotEmpty()) {
                    val valByte = if (body.size >= 2) body[1] else body[0]
                    _state.update { it.copy(wearDetection = (valByte.toInt() and 0xFF) == 1) }
                    changed = true
                }

                (JabraGnpCommands.MAIN_CONFIG shl 8) or JabraGnpCommands.CONFIG_USER_BUTTONS -> if (body.isNotEmpty()) {
                    val gesture = pendingButtonQueries.remove(pkt.sequence)
                    val actionCode = if (body.size >= 4) body[3].toInt() and 0xFF else body[0].toInt() and 0xFF
                    val parsedAction = WIRE_TO_ACTION[actionCode]
                    if (gesture != null && parsedAction != null) {
                        _state.update { st -> st.copy(touchMappings = st.touchMappings + (gesture to parsedAction)) }
                        changed = true
                    }
                }

                (JabraGnpCommands.MAIN_CONFIG shl 8) or JabraGnpCommands.CONFIG_AMBIENCE -> {
                    val correlated = pendingAmbienceSelectors.remove(pkt.sequence)
                    val (selector, valOffset) = when {
                        correlated != null -> correlated to 0
                        pkt.attribute == JabraGnpPacket.ATTR_EVENT && body.size >= 2 &&
                            (body[0].toInt() and 0xFF) in setOf(
                                JabraGnpCommands.SEL_MODE,
                                JabraGnpCommands.SEL_ANC_LEVEL,
                                JabraGnpCommands.SEL_HT_LEVEL,
                            ) -> (body[0].toInt() and 0xFF) to 1
                        pkt.attribute == JabraGnpPacket.ATTR_EVENT && body.size == 1 ->
                            JabraGnpCommands.SEL_MODE to 0
                        else -> null to 0
                    }
                    if (selector == JabraGnpCommands.SEL_SUPPORTED && body.size >= valOffset + 3) {
                        val htMax = body[valOffset + 1].toInt() and 0xFF
                        val ancMax = body[valOffset + 2].toInt() and 0xFF
                        _state.update {
                            it.copy(
                                capabilities = it.capabilities.copy(
                                    maxTransparencyLevel = htMax,
                                    maxAncLevel = ancMax,
                                ),
                            )
                        }
                        changed = true
                    } else if (selector == JabraGnpCommands.SEL_MODE && body.size > valOffset) {
                        val mode = when (body[valOffset].toInt() and 0xFF) {
                            0x02 -> NoiseMode.TRANSPARENCY
                            0x04 -> NoiseMode.ANC
                            else -> NoiseMode.OFF
                        }
                        _state.update { it.copy(noiseMode = mode) }
                        changed = true
                    } else if (selector == JabraGnpCommands.SEL_ANC_LEVEL && body.size > valOffset) {
                        _state.update { it.copy(ancLevel = body[valOffset].toInt() and 0xFF) }
                        changed = true
                    } else if (selector == JabraGnpCommands.SEL_HT_LEVEL && body.size > valOffset) {
                        _state.update { it.copy(transparencyLevel = body[valOffset].toInt() and 0xFF) }
                        changed = true
                    }
                }
            }
        }
        changed
    }

    /** Clears Spatial Audio state and hides the toggle when firmware NAKs or uses an incompatible 13/E4 format. */
    private fun disableSpatialAudio(): Boolean {
        pendingSpatialVerify = null
        pendingHeadTrackingVerify = null
        lastSpatialWriteWasPendingAck = false
        spatialWriteRejected = true
        val prev = _state.value
        if (!prev.spatialAudio &&
            !prev.spatialHeadTracking &&
            !prev.capabilities.hasSpatialAudio &&
            !prev.capabilities.hasSpatialHeadTracking
        ) {
            return false
        }
        _state.update {
            it.copy(
                spatialAudio = false,
                spatialHeadTracking = false,
                capabilities = it.capabilities.copy(
                    hasSpatialAudio = false,
                    hasSpatialHeadTracking = false,
                ),
            )
        }
        return true
    }

    /** Parses GNP `13/7D` EQ response: `[count, masterHi, masterLo, (maxQuarterDb, freq*3 u16BE, gain*60 s16BE, q*4096 u16BE)*count]`. */
    private fun parseGnpEq(body: ByteArray): Boolean {
        val count = body.firstOrNull()?.toInt()?.and(0xFF) ?: return false
        if (count == 0 || body.size < 3 + 7 * count) return false
        fun u16(i: Int) = ((body[i].toInt() and 0xFF) shl 8) or (body[i + 1].toInt() and 0xFF)
        val newMaxQuarterDb = ArrayList<Int>(count)
        val newFreqTimes3 = ArrayList<Int>(count)
        val newQTimes4096 = ArrayList<Int>(count)
        val parsedBands = List(count) { b ->
            val at = 3 + 7 * b
            val maxQ = (body[at].toInt() and 0xFF).coerceAtLeast(4)
            val freq3 = u16(at + 1)
            val gainDb = u16(at + 3).toShort().toInt() / 60.0f
            val q4096 = u16(at + 5)
            newMaxQuarterDb += maxQ
            newFreqTimes3 += freq3
            newQTimes4096 += q4096
            EqBand(freqHz = freq3 / 3, gainDb = gainDb, q = q4096 / 4096.0f)
        }
        eqCal = EqCalibration(newMaxQuarterDb, newFreqTimes3, newQTimes4096)
        _state.update { it.copy(customEqBands = parsedBands) }
        return true
    }

    private fun buildGnpEqWrite(gainsDb: List<Float>): JabraGnpPacket? {
        val cal = eqCal
        val count = minOf(gainsDb.size, cal.freqTimes3.size, cal.maxQuarterDb.size, cal.qTimes4096.size)
        if (count == 0) return null
        val payload = mutableListOf(
            JabraGnpCommands.CONFIG_EQ,
            count,
            0x00, // all bands parameter
            0x00, 0x00, // master gain 0
        )
        for (i in 0 until count) {
            val maxDb = cal.maxQuarterDb[i] / 4.0f
            val clampedGain = gainsDb[i].coerceIn(-maxDb, maxDb)
            val gainUnits = (clampedGain * 60f).roundToInt()
            val freq = cal.freqTimes3[i]
            val q = cal.qTimes4096[i]
            payload += listOf(
                (freq ushr 8) and 0xFF, freq and 0xFF,
                (gainUnits ushr 8) and 0xFF, gainUnits and 0xFF,
                (q ushr 8) and 0xFF, q and 0xFF,
            )
        }
        if (JabraGnpPacket.HEADER_SIZE + payload.size > JabraGnpPacket.MAX_LENGTH) return null
        return JabraGnpPacket(
            destination = JabraGnpPacket.DEST_HEADSET,
            source = JabraGnpPacket.SRC_PHONE,
            sequence = nextSeq(),
            attribute = JabraGnpPacket.ATTR_WRITE,
            main = JabraGnpCommands.MAIN_CONFIG,
            payload = ByteArray(payload.size) { payload[it].toByte() },
        )
    }

    /**
     * Parses STATUS `12/02` (`dualWithCradle`, e.g., Jabra Elite 10 / Elite 8 Active):
     * `[flags, localLevel, adcLo, adcHi, extraCount, (addr, reserved, level)...]`
     * Cradle address is `0x15`; Right bud is `4`; Left bud is `5` (local belongs to the other side).
     */
    private fun parseGnpBattery(body: ByteArray, prev: BatteryStatus): BatteryStatus {
        fun u8(index: Int): Int? = body.getOrNull(index)?.toInt()?.and(0xFF)
        val local = u8(1)?.takeIf { it in 0..100 }
        val extras = u8(4) ?: 0
        var cradle: Int? = null
        var other: Pair<Int, Int>? = null
        for (i in 0 until extras) {
            val base = 5 + 3 * i
            val addr = u8(base) ?: break
            val level = u8(base + 2)?.takeIf { it in 0..100 } ?: continue
            if (addr == ADDRESS_CRADLE) cradle = level else other = addr to level
        }
        val extraBud = other
        if (extraBud == null) {
            // When only one bud is active, TWM may have handed primary role to the sibling bud.
            // Disambiguate using prior L/R battery delta when distinguishable, otherwise preserve lastKnownLocalIsLeft.
            val inferredLocalIsLeft: Boolean? = when {
                local != null && prev.left.percent != null && prev.right.percent != null &&
                    kotlin.math.abs(prev.left.percent - prev.right.percent) >= 4 -> {
                    val distL = kotlin.math.abs(local - prev.left.percent)
                    val distR = kotlin.math.abs(local - prev.right.percent)
                    when {
                        distL <= 2 && distR >= 4 -> true
                        distR <= 2 && distL >= 4 -> false
                        else -> lastKnownLocalIsLeft
                    }
                }
                else -> lastKnownLocalIsLeft
            }
            if (inferredLocalIsLeft != null) lastKnownLocalIsLeft = inferredLocalIsLeft
            val absent = BatteryUnit(percent = null, charging = false, placement = BudPlacement.DISCONNECTED)
            return when (inferredLocalIsLeft) {
                true -> BatteryStatus(left = BatteryUnit(local), right = absent, case = BatteryUnit(cradle))
                false -> BatteryStatus(left = absent, right = BatteryUnit(local), case = BatteryUnit(cradle))
                null -> BatteryStatus(single = BatteryUnit(local), case = BatteryUnit(cradle))
            }
        }
        return if (extraBud.first == ADDRESS_RIGHT) {
            lastKnownLocalIsLeft = true
            BatteryStatus(left = BatteryUnit(local), right = BatteryUnit(extraBud.second), case = BatteryUnit(cradle))
        } else {
            lastKnownLocalIsLeft = false
            BatteryStatus(left = BatteryUnit(extraBud.second), right = BatteryUnit(local), case = BatteryUnit(cradle))
        }
    }

    override fun onHandshakeTimeout() {
        _state.update { it.copy(capabilities = DeviceCapabilities()) }
    }

    internal fun isRawCommandAllowed(attribute: Int, main: Int, sub: Int): Boolean =
        writeGuard.isAllowed(JabraGnpPacket.of(0, attribute, main, sub))

    companion object {
        private const val ADDRESS_RIGHT = 4
        private const val ADDRESS_CRADLE = 0x15

        private val GESTURE_TO_WIRE: Map<TouchGesture, Pair<Int, Int>> = mapOf(
            TouchGesture.SINGLE_LEFT to (0x00 to 0x00),
            TouchGesture.DOUBLE_LEFT to (0x00 to 0x01),
            TouchGesture.TRIPLE_LEFT to (0x00 to 0x02),
            TouchGesture.SINGLE_RIGHT to (0x01 to 0x00),
            TouchGesture.DOUBLE_RIGHT to (0x01 to 0x01),
            TouchGesture.TRIPLE_RIGHT to (0x01 to 0x02),
        )

        private val WIRE_TO_GESTURE: Map<Pair<Int, Int>, TouchGesture> =
            GESTURE_TO_WIRE.entries.associate { (g, pair) -> pair to g }

        private val ACTION_TO_WIRE: Map<TouchAction, Int> = mapOf(
            TouchAction.NONE to 0x00,
            TouchAction.PLAY_PAUSE to 0x01,
            TouchAction.NEXT_TRACK to 0x02,
            TouchAction.PREV_TRACK to 0x03,
            TouchAction.VOICE_ASSISTANT to 0x04,
            TouchAction.NOISE_CONTROL to 0x05,
        )

        private val WIRE_TO_ACTION: Map<Int, TouchAction> =
            ACTION_TO_WIRE.entries.associate { (a, b) -> b to a }
    }
}

/**
 * Driver for Jabra GAIA v3 models (Elite 2, 3, 3 Active, 4, 4 Active, 5, Connect 5t).
 */
class JabraGaiaDriver(
    deviceName: String,
    modelSpec: ModelSpec? = null,
) : EarbudDriver {
    override val driverName: String = "Jabra GAIA v3"

    private val ioLock = Any()
    private val parser = JabraGaiaParser()
    private var pollTick = 0

    private val writeGuard = WriteGuard<JabraGaiaPacket> { pkt ->
        if (!pkt.isCommand) return@WriteGuard false
        pkt.vendor == JabraGaiaPacket.VENDOR_JABRA &&
            (pkt.feature to pkt.operation) in ALLOWED_JABRA_OPS
    }

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "Jabra",
            modelName = modelSpec?.modelName ?: deviceName,
            protocolName = "Jabra GAIA v3",
            formFactor = modelSpec?.ui?.formFactor ?: UiFormFactor.TWS_COMPACT,
            accentHex = modelSpec?.ui?.accentHex ?: "#FFE600",
            capabilities = DeviceCapabilities(
                hasAnc = modelSpec?.hasFeature("anc") ?: true,
                hasTransparency = modelSpec?.hasFeature("ambient") ?: true,
                hasWearDetection = modelSpec?.hasFeature("in_ear") ?: true,
                hasHardwareEq = false,
                hasFindMyBuds = false,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = listOf(
        JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_CORE, 1),
        JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_BATTERY, 1),
        JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_SOUND_MODES, 4),
        JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_HEARTHROUGH, 1, byteArrayOf(0x00)),
        JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_WEAR, 1),
    ).filter { writeGuard.isAllowed(it) }.map { it.bytes() }

    override fun onPoll(): List<ByteArray> = buildList {
        val tick = synchronized(ioLock) { ++pollTick }
        add(JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_BATTERY, 1))
        if (tick % 2 == 0) {
            add(JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_SOUND_MODES, 4))
            add(JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_WEAR, 1))
        }
    }.filter { writeGuard.isAllowed(it) }.map { it.bytes() }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> {
        val packets = when (action) {
            is ProtocolAction.SetNoiseMode -> {
                val modeVal = when (action.mode) {
                    NoiseMode.OFF -> 0
                    NoiseMode.ANC -> 1
                    NoiseMode.TRANSPARENCY -> 2
                }
                _state.update { it.copy(noiseMode = action.mode) }
                listOf(JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_SOUND_MODES, 5, byteArrayOf(modeVal.toByte())))
            }

            is ProtocolAction.SetWearDetection -> {
                _state.update { it.copy(wearDetection = action.enabled) }
                listOf(JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_WEAR, 2, byteArrayOf(if (action.enabled) 1 else 2)))
            }

            ProtocolAction.RefreshBattery -> listOf(JabraGaiaPacket.command(JabraGaiaPacket.VENDOR_JABRA, FEATURE_BATTERY, 1))
            ProtocolAction.RefreshAll -> return onConnect()
            else -> emptyList()
        }
        return packets.filter { writeGuard.isAllowed(it) }.map { it.bytes() }
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        var changed = false
        for (pkt in parser.feed(bytes)) {
            if (!pkt.isReply && !pkt.isNotification) continue
            if (pkt.vendor != JabraGaiaPacket.VENDOR_JABRA) continue
            val payload = pkt.payload
            when (pkt.feature) {
                FEATURE_BATTERY -> if ((pkt.isNotification || pkt.operation == 1) && payload.size >= 2) {
                    val left = (payload[0].toInt() and 0xFF).takeIf { it in 0..100 }
                    val right = (payload[1].toInt() and 0xFF).takeIf { it in 0..100 }
                    val case = payload.getOrNull(2)?.toInt()?.and(0xFF)?.takeIf { it in 0..100 }
                    _state.update {
                        it.copy(
                            battery = BatteryStatus(
                                left = BatteryUnit(left),
                                right = BatteryUnit(right),
                                case = BatteryUnit(case),
                            ),
                        )
                    }
                    changed = true
                }

                FEATURE_SOUND_MODES -> if ((pkt.isNotification || pkt.operation == 4) && payload.isNotEmpty()) {
                    val mode = when (payload[0].toInt() and 0xFF) {
                        1 -> NoiseMode.ANC
                        2 -> NoiseMode.TRANSPARENCY
                        else -> NoiseMode.OFF
                    }
                    _state.update { it.copy(noiseMode = mode) }
                    changed = true
                }

                FEATURE_WEAR -> if ((pkt.isNotification || pkt.operation == 1) && payload.isNotEmpty()) {
                    _state.update { it.copy(wearDetection = (payload[0].toInt() and 0xFF) == 1) }
                    changed = true
                }
            }
        }
        changed
    }

    internal fun isRawCommandAllowed(vendor: Int, feature: Int, operation: Int): Boolean =
        writeGuard.isAllowed(JabraGaiaPacket.command(vendor, feature, operation))

    companion object {
        private const val FEATURE_CORE = 0
        private const val FEATURE_HEARTHROUGH = 4
        private const val FEATURE_BATTERY = 5
        private const val FEATURE_SOUND_MODES = 10
        private const val FEATURE_WEAR = 16

        private val ALLOWED_JABRA_OPS = setOf(
            FEATURE_CORE to 1,
            FEATURE_HEARTHROUGH to 1,
            FEATURE_BATTERY to 1,
            FEATURE_SOUND_MODES to 4,
            FEATURE_SOUND_MODES to 5,
            FEATURE_WEAR to 1,
            FEATURE_WEAR to 2,
        )
    }
}
