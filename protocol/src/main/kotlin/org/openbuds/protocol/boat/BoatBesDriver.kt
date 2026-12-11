// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.boat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.AncSubMode
import org.openbuds.protocol.BatteryUnit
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
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.catalog.ModelSpec
import java.security.SecureRandom
import kotlin.math.roundToInt

/**
 * Explicit BES TOTA v2 protocol driver for supported boAt BES-chipset earbuds
 * (e.g. Airdopes Supreme / Prime / Nirvana / Rockerz on RFCOMM `66666666-6666-6666-6666-666666666666`).
 *
 * Implements allow-listed telemetry & user feature controls verified from BES TOTA
 * command framing: battery (`0x04`), in-ear detection (`0x07`), touch map (`0x10`/`0x01`),
 * ANC/Ambient (`0x12`), 7-band EQ (`0x13`), spatial audio (`0x15`), and low-latency mode (`0x1A`).
 * Zero OTA/DFU, factory reset, or debug memory commands are permitted.
 */
class BoatBesDriver(
    deviceName: String = "Airdopes Supreme",
    private val modelSpec: ModelSpec? = DeviceCatalogParser.loadBundled().findModel(deviceName),
    private val hostSeedProvider: () -> ByteArray = {
        ByteArray(16).also { SecureRandom().nextBytes(it) }
    },
) : EarbudDriver {

    override val driverName: String = "boAt BES TOTA v2"

    private val ancOffByte: Byte = (modelSpec?.ancOffByte ?: 0x04).toByte()
    private val resolvedCapabilities: DeviceCapabilities =
        modelSpec?.toCapabilities(SUPPORTED_GESTURES, SUPPORTED_ACTIONS) ?: DEFAULT_FALLBACK_CAPABILITIES

    private val writeGuard = WriteGuard<Byte> { cmd ->
        cmd in ALLOWED_COMMANDS
    }

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = modelSpec?.brand ?: "boAt",
            modelName = modelSpec?.modelName ?: deviceName,
            protocolName = "BES TOTA v2 (SPP)",
            eqPresets = if (resolvedCapabilities.hasHardwareEq) BES_EQ_PRESETS else emptyList(),
            activeEqPresetId = if (resolvedCapabilities.hasHardwareEq) 0 else null,
            customEqBands = if (resolvedCapabilities.hasCustomHardwareEq) {
                BES_EQ_FREQS_HZ.map { EqBand(it, 0f) }
            } else {
                emptyList()
            },
            formFactor = modelSpec?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
            accentHex = modelSpec?.ui?.accentHex,
            capabilities = resolvedCapabilities,
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    private val ioLock = Any()
    private val extractor = BesTotaFrame.StreamExtractor()
    private val pendingTx = mutableListOf<ByteArray>()
    @Volatile
    private var hostSeed: ByteArray? = null
    @Volatile
    private var aesKey: ByteArray? = null
    private var pollTick = 0
    @Volatile
    private var handshakeComplete: Boolean = false

    override fun onConnect(): List<ByteArray> = synchronized(ioLock) {
        val seed = hostSeedProvider().also { hostSeed = it }
        aesKey = null
        handshakeComplete = false
        pendingTx.clear()
        val hello = BesTotaFrame.buildRandomRequest(seed)
        listOf(BesTotaFrame.wrapWireFrame(hello))
    }

    override fun onPoll(): List<ByteArray> {
        if (!handshakeComplete) return emptyList()
        val tick = synchronized(ioLock) { ++pollTick }
        if (tick % 2 != 0) return buildBatteryQueries()
        return buildList {
            addAll(buildBatteryQueries())
            if (resolvedCapabilities.hasAnc || resolvedCapabilities.hasTransparency) {
                encodeEncryptedCmd(CMD_ANC, byteArrayOf(0x01))?.let(::add)
            }
            if (resolvedCapabilities.hasLowLatency) {
                encodeEncryptedCmd(CMD_LOW_LATENCY, byteArrayOf(0x00))?.let(::add)
            }
            if (resolvedCapabilities.hasWearDetection) {
                encodeEncryptedCmd(CMD_IN_EAR, byteArrayOf(0x00))?.let(::add)
            }
            if (resolvedCapabilities.hasSpatialAudio) {
                encodeEncryptedCmd(CMD_SPATIAL, byteArrayOf(0x01))?.let(::add)
            }
        }
    }

    override fun drainPendingTx(): List<ByteArray> = synchronized(ioLock) {
        if (pendingTx.isEmpty()) return emptyList()
        pendingTx.toList().also { pendingTx.clear() }
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        var stateChanged = false
        for (frame in extractor.feed(bytes)) {
            if (!handshakeComplete) {
                if (handleHandshakeFrame(frame)) {
                    stateChanged = true
                    continue
                }
            }
            val key = aesKey
            val innerRaw = if (key != null && handshakeComplete) {
                Aes128Cbc.decrypt(key, frame) ?: frame
            } else {
                frame
            }
            val decoded = BesTotaFrame.decodeInnerResponse(innerRaw) ?: continue
            if (handleInnerCommand(decoded.first, decoded.second)) {
                stateChanged = true
            }
        }
        stateChanged
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> {
        if (!handshakeComplete) return emptyList()
        return when (action) {
            is ProtocolAction.SetNoiseMode -> {
                val targetSub = action.subMode ?: _state.value.ancSubMode
                val wireMode = when (action.mode) {
                    NoiseMode.OFF -> ancOffByte
                    NoiseMode.TRANSPARENCY -> 0x02.toByte()
                    NoiseMode.ANC -> when {
                        resolvedCapabilities.supportedAncSubModes.isEmpty() -> 0x01.toByte()
                        targetSub == AncSubMode.LOW -> 0x05.toByte()
                        targetSub == AncSubMode.MID -> 0x06.toByte()
                        targetSub == AncSubMode.HIGH -> 0x07.toByte()
                        else -> 0x01.toByte()
                    }
                }
                _state.update { it.copy(noiseMode = action.mode, ancSubMode = targetSub) }
                listOfNotNull(encodeEncryptedCmd(CMD_ANC, byteArrayOf(0x02, wireMode)))
            }

            is ProtocolAction.SetLowLatency -> {
                _state.update { it.copy(lowLatency = action.enabled) }
                listOfNotNull(
                    encodeEncryptedCmd(CMD_LOW_LATENCY, byteArrayOf(0x00, if (action.enabled) 0x01 else 0x00)),
                )
            }

            is ProtocolAction.SetWearDetection -> {
                _state.update { it.copy(wearDetection = action.enabled) }
                listOfNotNull(
                    encodeEncryptedCmd(CMD_IN_EAR, byteArrayOf(0x00, if (action.enabled) 0x01 else 0x00)),
                )
            }

            is ProtocolAction.SetSpatialAudio -> {
                _state.update { it.copy(spatialAudio = action.enabled) }
                listOfNotNull(
                    encodeEncryptedCmd(CMD_SPATIAL, byteArrayOf(0x02, if (action.enabled) 0x01 else 0x02)),
                )
            }

            is ProtocolAction.SetEqPreset -> {
                val preset = BES_EQ_PRESETS.firstOrNull { it.id == action.presetId } ?: return emptyList()
                val gains = if (preset.gainsDb.size == BES_EQ_FREQS_HZ.size) {
                    preset.gainsDb
                } else {
                    _state.value.customEqBands.map { it.gainDb }
                }
                _state.update { st ->
                    st.copy(
                        activeEqPresetId = preset.id,
                        customEqBands = BES_EQ_FREQS_HZ.mapIndexed { idx, freq ->
                            EqBand(freq, gains.getOrElse(idx) { 0f })
                        },
                    )
                }
                listOfNotNull(encodeEncryptedCmd(CMD_EQ, encodeEqPayload(gains)))
            }

            is ProtocolAction.SetCustomEq -> {
                val clamped = BES_EQ_FREQS_HZ.indices.map { idx ->
                    action.gainsDb.getOrElse(idx) { 0f }.coerceIn(-5f, 5f)
                }
                _state.update { st ->
                    st.copy(
                        activeEqPresetId = CUSTOM_EQ_PRESET_ID,
                        customEqBands = BES_EQ_FREQS_HZ.mapIndexed { idx, freq ->
                            EqBand(freq, clamped[idx])
                        },
                    )
                }
                listOfNotNull(encodeEncryptedCmd(CMD_EQ, encodeEqPayload(clamped)))
            }

            is ProtocolAction.SetTouchMapping -> {
                val target = GESTURE_TO_WIRE[action.gesture] ?: return emptyList()
                val actionByte = ACTION_TO_WIRE[action.action] ?: return emptyList()
                _state.update { st ->
                    st.copy(touchMappings = st.touchMappings + (action.gesture to action.action))
                }
                listOfNotNull(
                    encodeEncryptedCmd(CMD_TOUCH_WRITE, byteArrayOf(target.first, target.second, actionByte)),
                )
            }

            ProtocolAction.RefreshBattery -> buildBatteryQueries()

            ProtocolAction.RefreshAll -> buildInitialQueries()

            else -> emptyList()
        }
    }

    override fun buildReadBack(action: ProtocolAction): List<ByteArray> {
        if (!handshakeComplete) return emptyList()
        return when (action) {
            is ProtocolAction.SetNoiseMode -> listOfNotNull(encodeEncryptedCmd(CMD_ANC, byteArrayOf(0x01)))
            is ProtocolAction.SetLowLatency -> listOfNotNull(encodeEncryptedCmd(CMD_LOW_LATENCY, byteArrayOf(0x00)))
            is ProtocolAction.SetWearDetection -> listOfNotNull(encodeEncryptedCmd(CMD_IN_EAR, byteArrayOf(0x00)))
            is ProtocolAction.SetSpatialAudio -> listOfNotNull(encodeEncryptedCmd(CMD_SPATIAL, byteArrayOf(0x01)))
            is ProtocolAction.SetTouchMapping -> listOfNotNull(encodeEncryptedCmd(CMD_TOUCH_READ, null))
            else -> emptyList()
        }
    }

    private fun handleHandshakeFrame(frame: ByteArray): Boolean {
        val budSeed = BesTotaFrame.parseBudRandom(frame)
        if (budSeed != null) {
            val host = hostSeed ?: return true
            val (hash, derivedKey) = BesTotaFrame.deriveHashAndAesKey(budSeed, host)
            aesKey = derivedKey
            val confirm = BesTotaFrame.buildHashConfirm(hash)
            pendingTx += BesTotaFrame.wrapWireFrame(confirm)
            return true
        }
        if (BesTotaFrame.isHandshakeSuccess(frame)) {
            handshakeComplete = true
            pendingTx += buildInitialQueries()
            return true
        }
        return false
    }

    private fun buildBatteryQueries(): List<ByteArray> = listOfNotNull(
        encodeEncryptedCmd(CMD_BATTERY, byteArrayOf(0x01)), // Left
        encodeEncryptedCmd(CMD_BATTERY, byteArrayOf(0x02)), // Right
        encodeEncryptedCmd(CMD_BATTERY, byteArrayOf(0x03)), // Case
    )

    private fun buildInitialQueries(): List<ByteArray> = buildList {
        addAll(buildBatteryQueries())
        if (resolvedCapabilities.hasAnc || resolvedCapabilities.hasTransparency) {
            encodeEncryptedCmd(CMD_ANC, byteArrayOf(0x01))?.let(::add)
        }
        if (resolvedCapabilities.hasLowLatency) {
            encodeEncryptedCmd(CMD_LOW_LATENCY, byteArrayOf(0x00))?.let(::add)
        }
        if (resolvedCapabilities.hasWearDetection) {
            encodeEncryptedCmd(CMD_IN_EAR, byteArrayOf(0x00))?.let(::add)
        }
        if (resolvedCapabilities.hasSpatialAudio) {
            encodeEncryptedCmd(CMD_SPATIAL, byteArrayOf(0x01))?.let(::add)
        }
        if (resolvedCapabilities.hasTouchCustomization) {
            encodeEncryptedCmd(CMD_TOUCH_READ, null)?.let(::add)
        }
    }

    private fun handleInnerCommand(cmd: Int, args: ByteArray): Boolean {
        when (cmd) {
            CMD_BATTERY.toInt() -> {
                if (args.size < 2) return false
                val unit = args[0].toInt() and 0xFF
                val pct = args[1].toInt() and 0xFF
                if (pct !in 0..100) return false
                _state.update { st ->
                    val b = st.battery
                    val updated = when (unit) {
                        1 -> if (modelSpec?.singleUnitBattery == true) {
                            b.copy(single = BatteryUnit(pct))
                        } else {
                            b.copy(left = BatteryUnit(pct))
                        }
                        2 -> b.copy(right = BatteryUnit(pct))
                        3 -> b.copy(case = BatteryUnit(pct))
                        else -> return@update st
                    }
                    st.copy(battery = updated)
                }
                return true
            }

            CMD_IN_EAR.toInt() -> {
                if (args.isEmpty()) return false
                val subType = args[0].toInt() and 0xFF
                when (subType) {
                    0 -> {
                        if (args.size < 2) return false
                        val enabled = (args[1].toInt() and 0xFF) == 1
                        val leftWorn = if (args.size >= 3) (args[2].toInt() and 0xFF) == 1 else _state.value.leftWorn
                        val rightWorn = if (args.size >= 5) (args[4].toInt() and 0xFF) == 1 else _state.value.rightWorn
                        _state.update {
                            it.copy(
                                wearDetection = enabled,
                                leftWorn = leftWorn,
                                rightWorn = rightWorn,
                            )
                        }
                        return true
                    }
                    1 -> {
                        if (args.size < 3) return false
                        val worn = (args[2].toInt() and 0xFF) == 1
                        _state.update { it.copy(leftWorn = worn) }
                        return true
                    }
                    2 -> {
                        if (args.size < 3) return false
                        val worn = (args[2].toInt() and 0xFF) == 1
                        _state.update { it.copy(rightWorn = worn) }
                        return true
                    }
                    else -> return false
                }
            }

            CMD_ANC.toInt() -> {
                if (args.isEmpty()) return false
                val rawMode = args[0].toInt() and 0xFF
                val (mode, sub) = when (rawMode) {
                    1 -> NoiseMode.ANC to _state.value.ancSubMode
                    2 -> NoiseMode.TRANSPARENCY to _state.value.ancSubMode
                    5 -> NoiseMode.ANC to AncSubMode.LOW
                    6 -> NoiseMode.ANC to AncSubMode.MID
                    7 -> NoiseMode.ANC to AncSubMode.HIGH
                    3, 4 -> NoiseMode.OFF to _state.value.ancSubMode
                    else -> return false
                }
                _state.update { it.copy(noiseMode = mode, ancSubMode = sub) }
                return true
            }

            CMD_LOW_LATENCY.toInt() -> {
                if (args.isEmpty()) return false
                val enabled = (args[0].toInt() and 0xFF) == 1
                _state.update { it.copy(lowLatency = enabled) }
                return true
            }

            CMD_EQ.toInt() -> {
                val bandBytes = when {
                    args.size >= 8 && args[0] == 0x04.toByte() -> args.copyOfRange(1, 8)
                    args.size >= 7 -> args.copyOfRange(0, 7)
                    else -> return false
                }
                val bands = BES_EQ_FREQS_HZ.mapIndexed { idx, freq ->
                    val shifted = (bandBytes[idx].toInt() and 0xFF).coerceIn(0, 10)
                    EqBand(freq, (shifted - 5).toFloat())
                }
                _state.update { it.copy(customEqBands = bands) }
                return true
            }

            CMD_SPATIAL.toInt() -> {
                if (args.isEmpty()) return false
                val enabled = (args[0].toInt() and 0xFF) == 1
                _state.update { it.copy(spatialAudio = enabled) }
                return true
            }

            CMD_TOUCH_READ.toInt() -> {
                if (args.size < 2) return false
                val parsed = mutableMapOf<TouchGesture, TouchAction>()
                var idx = 0
                while (idx + 1 < args.size) {
                    val slot = args[idx].toInt() and 0xFF
                    val rawAction = args[idx + 1].toInt() and 0xFF
                    idx += 2
                    if (slot == 0 || slot == 0xFE || slot == 0xFF) break
                    val gesture = SLOT_TO_GESTURE[slot] ?: continue
                    val action = wireRxActionToEnum(rawAction) ?: continue
                    parsed[gesture] = action
                }
                if (parsed.isEmpty()) return false
                _state.update { it.copy(touchMappings = it.touchMappings + parsed) }
                return true
            }

            else -> return false
        }
    }

    private fun wireRxActionToEnum(rawByte: Int): TouchAction? = WIRE_CODE_TO_ACTION[rawByte]

    private fun encodeEqPayload(gainsDb: List<Float>): ByteArray = ByteArray(8).apply {
        this[0] = 0x04
        for (i in 0 until BES_EQ_FREQS_HZ.size) {
            val clamped = gainsDb.getOrElse(i) { 0f }.coerceIn(-5f, 5f)
            this[i + 1] = (clamped + 5f).roundToInt().coerceIn(0, 10).toByte()
        }
    }

    private fun encodeEncryptedCmd(cmd: Byte, payload: ByteArray?): ByteArray? {
        if (!writeGuard.isAllowed(cmd)) return null
        val key = aesKey ?: return null
        val inner = BesTotaFrame.encodeInnerCommand(cmd, payload)
        val encrypted = Aes128Cbc.encryptZeroPadded(key, inner)
        return BesTotaFrame.wrapWireFrame(encrypted)
    }

    companion object {
        private const val CMD_TOUCH_WRITE: Byte = 0x01
        private const val CMD_BATTERY: Byte = 0x04
        private const val CMD_IN_EAR: Byte = 0x07
        private const val CMD_TOUCH_READ: Byte = 0x10
        private const val CMD_ANC: Byte = 0x12
        private const val CMD_EQ: Byte = 0x13
        private const val CMD_SPATIAL: Byte = 0x15
        private const val CMD_LOW_LATENCY: Byte = 0x1A

        private const val CUSTOM_EQ_PRESET_ID = 5

        private val ALLOWED_COMMANDS = setOf(
            CMD_TOUCH_WRITE,
            CMD_BATTERY,
            CMD_IN_EAR,
            CMD_TOUCH_READ,
            CMD_ANC,
            CMD_EQ,
            CMD_SPATIAL,
            CMD_LOW_LATENCY,
        )

        val BES_EQ_FREQS_HZ: List<Int> = listOf(60, 120, 250, 750, 2000, 5000, 15000)

        val BES_EQ_PRESETS: List<EqPreset> = listOf(
            EqPreset(0, "Balanced", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f)),
            EqPreset(1, "Pop", listOf(-1f, 2f, 4f, 4f, 2f, 0f, -1f)),
            EqPreset(2, "Rock", listOf(4f, 3f, 0f, -1f, 2f, 4f, 5f)),
            EqPreset(3, "Jazz", listOf(3f, 2f, -1f, 2f, 3f, 2f, 3f)),
            EqPreset(4, "Club", listOf(4f, 3f, 2f, 0f, 2f, 3f, 3f)),
            EqPreset(CUSTOM_EQ_PRESET_ID, "Custom", emptyList()),
        )

        val SUPPORTED_GESTURES: List<TouchGesture> = ModelSpec.DEFAULT_GESTURES

        val SUPPORTED_ACTIONS: List<TouchAction> = ModelSpec.DEFAULT_ACTIONS

        val DEFAULT_FALLBACK_CAPABILITIES = DeviceCapabilities(
            hasAnc = true,
            hasTransparency = true,
            supportedAncSubModes = listOf(AncSubMode.HIGH, AncSubMode.MID, AncSubMode.LOW),
            hasLowLatency = true,
            hasWearDetection = true,
            hasSpatialAudio = true,
            hasTouchCustomization = true,
            supportedTouchGestures = SUPPORTED_GESTURES,
            supportedTouchActions = SUPPORTED_ACTIONS,
            hasHardwareEq = true,
            hasCustomHardwareEq = true,
            hasFindMyBuds = false,
        )

        private val GESTURE_TO_WIRE: Map<TouchGesture, Pair<Byte, Byte>> = mapOf(
            TouchGesture.SINGLE_LEFT to (0x01.toByte() to 0x01.toByte()),
            TouchGesture.SINGLE_RIGHT to (0x02.toByte() to 0x01.toByte()),
            TouchGesture.DOUBLE_LEFT to (0x01.toByte() to 0x02.toByte()),
            TouchGesture.DOUBLE_RIGHT to (0x02.toByte() to 0x02.toByte()),
            TouchGesture.TRIPLE_LEFT to (0x01.toByte() to 0x03.toByte()),
            TouchGesture.TRIPLE_RIGHT to (0x02.toByte() to 0x03.toByte()),
            TouchGesture.LONG_PRESS_LEFT to (0x01.toByte() to 0x04.toByte()),
            TouchGesture.LONG_PRESS_RIGHT to (0x02.toByte() to 0x04.toByte()),
        )

        private val SLOT_TO_GESTURE: Map<Int, TouchGesture> = mapOf(
            1 to TouchGesture.SINGLE_LEFT,
            2 to TouchGesture.SINGLE_RIGHT,
            3 to TouchGesture.DOUBLE_LEFT,
            4 to TouchGesture.DOUBLE_RIGHT,
            5 to TouchGesture.TRIPLE_LEFT,
            6 to TouchGesture.TRIPLE_RIGHT,
            7 to TouchGesture.LONG_PRESS_LEFT,
            8 to TouchGesture.LONG_PRESS_RIGHT,
        )

        private val WIRE_CODE_TO_ACTION: Map<Int, TouchAction> = mapOf(
            0x00 to TouchAction.NONE,
            0x01 to TouchAction.PREV_TRACK,
            0x02 to TouchAction.NEXT_TRACK,
            0x03 to TouchAction.NOISE_CONTROL,
            0x04 to TouchAction.CALLBACK,
            0x05 to TouchAction.VOLUME_UP,
            0x06 to TouchAction.VOLUME_DOWN,
            0x07 to TouchAction.PLAY,
            0x08 to TouchAction.PAUSE,
            0x09 to TouchAction.VOICE_ASSISTANT,
            0x0A to TouchAction.PLAY_PAUSE,
            0x0B to TouchAction.LOW_LATENCY,
            0x0C to TouchAction.SPATIAL_AUDIO,
            0x0D to TouchAction.SPEAK_THRU,
            0x0F to TouchAction.NONE,
        )

        private val ACTION_TO_WIRE: Map<TouchAction, Byte> = mapOf(
            TouchAction.NONE to 0x0F.toByte(),
            TouchAction.PREV_TRACK to 0x01.toByte(),
            TouchAction.NEXT_TRACK to 0x02.toByte(),
            TouchAction.NOISE_CONTROL to 0x03.toByte(),
            TouchAction.CALLBACK to 0x04.toByte(),
            TouchAction.VOLUME_UP to 0x05.toByte(),
            TouchAction.VOLUME_DOWN to 0x06.toByte(),
            TouchAction.PLAY to 0x07.toByte(),
            TouchAction.PAUSE to 0x08.toByte(),
            TouchAction.VOICE_ASSISTANT to 0x09.toByte(),
            TouchAction.PLAY_PAUSE to 0x0A.toByte(),
            TouchAction.LOW_LATENCY to 0x0B.toByte(),
            TouchAction.SPATIAL_AUDIO to 0x0C.toByte(),
            TouchAction.SPEAK_THRU to 0x0D.toByte(),
        )
    }
}
