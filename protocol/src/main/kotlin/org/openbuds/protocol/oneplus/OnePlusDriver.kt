// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.oneplus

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
import org.openbuds.protocol.catalog.ModelSpec
import kotlin.math.roundToInt

private data class OpoAncProfile(
    val offBit: Int = 0,
    val genericAncBit: Int = 1,
    val transBit: Int = 2,
    val highBit: Int? = 4,
    val midBit: Int? = 5,
    val lowBit: Int? = 6,
    val adaptiveBit: Int? = 7,
    val offReportMask: Int = 0x0009,
    val transReportMask: Int = 0x0304,
) {
    val subModes: List<AncSubMode>
        get() = listOfNotNull(
            highBit?.let { AncSubMode.HIGH },
            midBit?.let { AncSubMode.MID },
            lowBit?.let { AncSubMode.LOW },
            adaptiveBit?.let { AncSubMode.ADAPTIVE },
        )
}

/**
 * Pure-Kotlin driver for OnePlus, OPPO, and realme Bluetooth earbuds & neckbands
 * using the HeyMelody / OPOv1 RFCOMM protocol.
 *
 * Verified for neckbands (OnePlus Bullets Wireless Z3 / Z2 ANC / Z2) and TWS buds
 * (OnePlus Buds / Nord Buds, OPPO Enco, realme Buds).
 */
class OnePlusDriver(
    private val deviceName: String,
    private val catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "OnePlus / HeyMelody (OPOv1)"

    private val isNeckband: Boolean =
        catalogMatch?.ui?.formFactor == UiFormFactor.NECKBAND ||
            deviceName.contains("bullets", ignoreCase = true) ||
            deviceName.contains("wireless", ignoreCase = true)

    private val supportsAnc: Boolean =
        catalogMatch?.hasFeature("anc") == true ||
            deviceName.contains("anc", ignoreCase = true) ||
            deviceName.contains("buds 3", ignoreCase = true) ||
            deviceName.contains("buds 4", ignoreCase = true) ||
            deviceName.contains("buds pro", ignoreCase = true) ||
            deviceName.contains("nord buds", ignoreCase = true)

    private val supportsSpatial: Boolean =
        catalogMatch?.hasFeature("spatial_audio") == true ||
            deviceName.contains("z3", ignoreCase = true) ||
            deviceName.contains("buds 3", ignoreCase = true) ||
            deviceName.contains("buds 4", ignoreCase = true)

    private val supportsGameMode: Boolean =
        catalogMatch?.hasFeature("low_latency") == true || !isNeckband

    private val supportsInEar: Boolean =
        catalogMatch?.hasFeature("in_ear") == true && !isNeckband

    private val legacyEqModeIds = listOf(11, 12, 13, 14)

    private val ioLock = Any()
    private val framer = OpoPacketFramer()
    private var seq = 1
    private var pollTick = 0
    private var customPresetId = 0
    private var customPresetTag = byteArrayOf((-6).toByte(), 6.toByte())
    private var hasReceivedCustomEq = false
    private var customFreqs = inferDefaultEqBands(null, deviceName)
    private var activeGameFeatureId = OpoCommands.FEAT_GAME_MODE
    private val keyFnEntries = mutableListOf<IntArray>()
    private var ancProfile: OpoAncProfile = inferAncProfile(null, deviceName, isNeckband, supportsAnc)
    private var supportsWearBit: Boolean? = null
    private var supportsDualBit: Boolean? = null
    private var supportsBassWaveBit: Boolean? = null
    private var detectedPidHex: String? = null
    private var spatialDisabledByModel: Boolean =
        catalogMatch?.id == "realme_techlife_buds" || catalogMatch?.id == "realme_techlife_buds_t100"
    private var pendingSpatialVerify: Boolean? = null
    private var spatialWriteRejected: Boolean = false
    private var pendingDualVerify: Boolean = false
    private var dualWriteRejected: Boolean = false
    private var pendingBassWaveVerify: Boolean = false
    private var bassWaveWriteRejected: Boolean = false

    private val initialBrand: String = catalogMatch?.brand ?: when {
        deviceName.contains("oppo", ignoreCase = true) -> "OPPO"
        deviceName.contains("realme", ignoreCase = true) -> "realme"
        else -> "OnePlus"
    }

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = initialBrand,
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            eqPresets = inferEqPresets(null, deviceName, initialBrand),
            customEqBands = customFreqs.map { EqBand(freqHz = it, gainDb = 0f) },
            formFactor = catalogMatch?.ui?.formFactor
                ?: if (isNeckband) UiFormFactor.NECKBAND else UiFormFactor.TWS_STEM_CASE,
            accentHex = catalogMatch?.ui?.accentHex ?: "#EB0028",
            capabilities = DeviceCapabilities(
                hasAnc = supportsAnc,
                hasTransparency = supportsAnc,
                supportedAncSubModes = if (supportsAnc) ancProfile.subModes else emptyList(),
                hasLowLatency = supportsGameMode,
                hasWearDetection = supportsInEar,
                hasSpatialAudio = supportsSpatial && !spatialDisabledByModel,
                hasHardwareEq = true,
                hasCustomHardwareEq = true,
                hasFindMyBuds = true,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    private fun nextSeq(): Int = synchronized(ioLock) {
        val current = seq
        seq = if (seq >= 0xBF) 1 else seq + 1
        current
    }

    override fun onConnect(): List<ByteArray> {
        val frames = mutableListOf(
            OpoCommands.buildPacket(OpoCommands.CMD_HANDSHAKE, nextSeq()),
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_PRODUCT_ID, nextSeq()),
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_FIRMWARE, nextSeq()),
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_BATTERY, 0xF0),
            OpoCommands.buildPacket(
                OpoCommands.CMD_REGISTER_NOTIFY,
                nextSeq(),
                byteArrayOf(
                    0x04,
                    OpoCommands.EVT_BATTERY.toByte(),
                    OpoCommands.EVT_WEARING.toByte(),
                    OpoCommands.EVT_ANC.toByte(),
                    OpoCommands.EVT_GAME_MODE.toByte(),
                ),
            ),
            OpoCommands.buildPacket(
                OpoCommands.CMD_QUERY_STATUS,
                nextSeq(),
                byteArrayOf(
                    0x07,
                    OpoCommands.FEAT_AUTO_PLAY_PAUSE.toByte(),
                    OpoCommands.FEAT_GAME_MODE.toByte(),
                    OpoCommands.FEAT_GAME_MODE_MAIN.toByte(),
                    OpoCommands.FEAT_DUAL_DEVICE.toByte(),
                    OpoCommands.FEAT_SPATIAL_SOUND.toByte(),
                    OpoCommands.FEAT_BASSWAVE.toByte(),
                    OpoCommands.FEAT_GOLDEN_SOUND.toByte(),
                ),
            ),
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_KEY_FUNCTION, nextSeq()),
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_EQ, nextSeq()),
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_EQ_ALL, nextSeq()),
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_BASSWAVE_LEVEL, nextSeq()),
        )
        if (!isNeckband) {
            frames += OpoCommands.buildPacket(OpoCommands.CMD_QUERY_WEARING, nextSeq())
        }
        if (supportsAnc) {
            frames += OpoCommands.buildPacket(
                OpoCommands.CMD_QUERY_ANC,
                nextSeq(),
                byteArrayOf(0x01, 0x01),
            )
        }
        return frames
    }

    override fun onPoll(): List<ByteArray> = synchronized(ioLock) {
        val tick = ++pollTick
        buildList {
            add(OpoCommands.buildPacket(OpoCommands.CMD_QUERY_BATTERY, 0xF0))
            if (tick % 2 == 0 &&
                pendingSpatialVerify == null &&
                !pendingDualVerify &&
                !pendingBassWaveVerify
            ) {
                add(
                    OpoCommands.buildPacket(
                        OpoCommands.CMD_QUERY_STATUS,
                        nextSeq(),
                        byteArrayOf(
                            0x06,
                            OpoCommands.FEAT_AUTO_PLAY_PAUSE.toByte(),
                            OpoCommands.FEAT_GAME_MODE.toByte(),
                            OpoCommands.FEAT_GAME_MODE_MAIN.toByte(),
                            OpoCommands.FEAT_DUAL_DEVICE.toByte(),
                            OpoCommands.FEAT_SPATIAL_SOUND.toByte(),
                            OpoCommands.FEAT_BASSWAVE.toByte(),
                        ),
                    ),
                )
                if (_state.value.capabilities.hasAnc) {
                    add(
                        OpoCommands.buildPacket(
                            OpoCommands.CMD_QUERY_ANC,
                            nextSeq(),
                            byteArrayOf(0x01, 0x01),
                        ),
                    )
                }
            }
        }
    }

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (msg in framer.feed(bytes)) {
            handleMessage(msg)
        }
        _state.value != before
    }

    private fun handleMessage(msg: OpoMessage) {
        val p = msg.payload
        when (msg.cmd) {
            OpoCommands.RESP_HANDSHAKE -> {
                if (p.size >= 2 && p[0].toInt() == 0) {
                    applyHandshakeBitmap(p)
                }
            }

            OpoCommands.RESP_PRODUCT_ID -> {
                if (p.size >= 4 && p[0].toInt() == 0) {
                    val lePid = "%02X%02X%02X".format(
                        p[3].toInt() and 0xFF,
                        p[2].toInt() and 0xFF,
                        p[1].toInt() and 0xFF,
                    )
                    val bePid = "%02X%02X%02X".format(
                        p[1].toInt() and 0xFF,
                        p[2].toInt() and 0xFF,
                        p[3].toInt() and 0xFF,
                    )
                    val pidHex = if (OpoCommands.PRODUCT_ID_TO_MODEL.containsKey(lePid) || !OpoCommands.PRODUCT_ID_TO_MODEL.containsKey(bePid)) {
                        lePid
                    } else {
                        bePid
                    }
                    val knownModel = OpoCommands.PRODUCT_ID_TO_MODEL[pidHex]
                    detectedPidHex = pidHex
                    ancProfile = inferAncProfile(pidHex, deviceName, isNeckband || pidHex.startsWith("05"), supportsAnc)
                    spatialDisabledByModel = pidHex in NO_SPATIAL_PIDS
                    val presetsForModel = inferEqPresets(pidHex, knownModel ?: deviceName, initialBrand)
                    if (!hasReceivedCustomEq) {
                        customFreqs = inferDefaultEqBands(pidHex, knownModel ?: deviceName)
                    }
                    _state.update { s ->
                        val isZ3 = pidHex == "051014"
                        val isNeck = isNeckband || pidHex.startsWith("05")
                        s.copy(
                            modelName = knownModel ?: "${s.deviceName} ($pidHex)",
                            formFactor = if (isNeck) UiFormFactor.NECKBAND else s.formFactor,
                            eqPresets = presetsForModel,
                            customEqBands = if (!hasReceivedCustomEq) {
                                customFreqs.map { EqBand(freqHz = it, gainDb = 0f) }
                            } else {
                                s.customEqBands
                            },
                            capabilities = s.capabilities.copy(
                                hasSpatialAudio = !spatialDisabledByModel && !spatialWriteRejected &&
                                    (s.capabilities.hasSpatialAudio || isZ3),
                                hasWearDetection = supportsWearBit ?: s.capabilities.hasWearDetection,
                                hasHardwareEq = s.capabilities.hasHardwareEq && presetsForModel.isNotEmpty(),
                                supportedAncSubModes = if (s.capabilities.hasAnc) ancProfile.subModes else emptyList(),
                            ),
                        )
                    }
                }
            }

            OpoCommands.RESP_FIRMWARE -> {
                if (p.size >= 3 && p[0].toInt() == 0) {
                    val text = p.copyOfRange(2, p.size).decodeToString().trim()
                    val parts = text.split(',').map { it.trim() }
                    val version = parts.chunked(3).firstOrNull { it.size == 3 }?.get(2)
                        ?: text.takeIf { it.isNotEmpty() }
                    if (!version.isNullOrBlank()) {
                        _state.update { it.copy(firmware = version) }
                    }
                }
            }

            OpoCommands.RESP_BATTERY -> {
                if (p.size >= 2 && p[0].toInt() == 0) {
                    parseBatteryPairs(p, offset = 1)
                }
            }

            OpoCommands.RESP_KEY_FUNCTION -> {
                if (p.size >= 2 && p[0].toInt() == 0) {
                    parseKeyFunctions(p)
                }
            }

            OpoCommands.RESP_WEARING -> {
                if (p.size >= 4 && p[0].toInt() == 0) {
                    applyWearingPairs(p, offset = 1)
                }
            }

            OpoCommands.RESP_ANC -> {
                if (p.size >= 4 && p[0].toInt() == 0 && p[1].toInt() == 1 && p[2].toInt() == 1) {
                    applyAncMask(readLeInt(p, 3))
                }
            }

            OpoCommands.RESP_STATUS -> {
                if (p.size >= 2 && p[0].toInt() == 0) {
                    applyFeaturePairs(p, offset = 1, isFullSnapshot = true)
                }
            }

            OpoCommands.CMD_FEATURE_PUSH -> {
                if (p.isNotEmpty()) {
                    applyFeaturePairs(p, offset = 0, isFullSnapshot = false)
                }
            }

            OpoCommands.RESP_EQ -> {
                if (p.size >= 2 && p[0].toInt() == 0) {
                    applyEqMode(p[1].toInt() and 0xFF)
                }
            }

            OpoCommands.CMD_EQ_CHANGED -> {
                if (p.isNotEmpty()) {
                    applyEqMode(p[0].toInt() and 0xFF)
                }
            }

            OpoCommands.RESP_EQ_ALL -> {
                parseCustomEqList(p)
            }

            OpoCommands.RESP_SAVE_CUSTOM_EQ -> {
                if (p.size >= 2 && p[0].toInt() == 0) {
                    customPresetId = p[1].toInt() and 0xFF
                    _state.update { it.copy(activeEqPresetId = null) }
                }
            }

            OpoCommands.RESP_BASSWAVE_LEVEL -> {
                if (p.size >= 4 &&
                    p[0].toInt() == 0 &&
                    (p[1].toInt() and 0xFF) == 0xFB &&
                    (p[2].toInt() and 0xFF) == 0x05
                ) {
                    val lvl = p[3].toInt().coerceIn(-5, 5)
                    _state.update { s ->
                        s.copy(
                            bassWaveLevel = lvl,
                            capabilities = s.capabilities.copy(
                                hasBassWave = (supportsBassWaveBit == true || s.capabilities.hasBassWave) && !bassWaveWriteRejected,
                            ),
                        )
                    }
                }
            }

            OpoCommands.RESP_SPATIAL_TYPE -> {
                if (p.size >= 2 && p[0].toInt() == 0) {
                    _state.update { it.copy(spatialAudio = (p[1].toInt() and 0xFF) != 0) }
                }
            }

            OpoCommands.CMD_SPATIAL_TYPE_PUSH -> {
                if (p.isNotEmpty()) {
                    _state.update { it.copy(spatialAudio = (p[0].toInt() and 0xFF) != 0) }
                }
            }

            OpoCommands.CMD_ACTIVE_REPORT -> {
                if (p.isEmpty()) return
                when (p[0].toInt() and 0xFF) {
                    OpoCommands.EVT_BATTERY -> parseBatteryPairs(p, offset = 1)
                    OpoCommands.EVT_ANC -> {
                        if (p.size >= 4 && p[1].toInt() == 1 && p[2].toInt() == 1) {
                            applyAncMask(readLeInt(p, 3))
                        }
                    }
                    OpoCommands.EVT_GAME_MODE -> {
                        if (p.size >= 2) {
                            _state.update { it.copy(lowLatency = (p[1].toInt() and 0xFF) != 0) }
                        }
                    }
                    OpoCommands.EVT_WEARING -> {
                        if (p.size >= 4) {
                            applyWearingPairs(p, offset = 1)
                        }
                    }
                }
            }
        }
    }

    private fun parseBatteryPairs(p: ByteArray, offset: Int) {
        if (offset >= p.size) return
        val count = p[offset].toInt() and 0xFF
        if (count == 0 || offset + 1 + count * 2 > p.size) return

        var left: BatteryUnit? = null
        var right: BatteryUnit? = null
        var caseUnit: BatteryUnit? = null

        for (i in 0 until count) {
            val idx = p[offset + 1 + i * 2].toInt() and 0xFF
            val raw = p[offset + 2 + i * 2].toInt() and 0xFF
            val lvl = (raw and 0x7F).takeIf { it in 0..100 }
            val chg = lvl != null && (raw and 0x80) != 0
            // Byte 0x00 (0%, not charging) indicates an absent/docked sensor on OPOv1 (e.g. realme T100).
            val unit = if (lvl == 0 && !chg) {
                BatteryUnit(percent = null, charging = false, placement = BudPlacement.DISCONNECTED)
            } else {
                val placement = if (chg) BudPlacement.IN_OPEN_CASE else BudPlacement.UNKNOWN
                BatteryUnit(percent = lvl, charging = chg, placement = placement)
            }
            when (idx) {
                1 -> left = unit
                2 -> right = unit
                3 -> caseUnit = unit
            }
        }

        _state.update { s ->
            fun mergeBud(incoming: BatteryUnit?, prev: BatteryUnit): BatteryUnit {
                if (incoming == null) return prev
                val resolvedPlacement = when {
                    incoming.placement != BudPlacement.UNKNOWN -> incoming.placement
                    // Preserve explicit placement from 0x8109 (e.g. bud at 100% in open case with charging=false)
                    prev.placement == BudPlacement.IN_OPEN_CASE ||
                        prev.placement == BudPlacement.IN_EAR ||
                        prev.placement == BudPlacement.OUT_OF_EAR -> prev.placement
                    else -> BudPlacement.UNKNOWN
                }
                return incoming.copy(placement = resolvedPlacement)
            }
            val useSingle = s.formFactor == UiFormFactor.NECKBAND ||
                s.formFactor == UiFormFactor.OVER_EAR ||
                s.formFactor == UiFormFactor.OPEN_EAR
            val battery = if (useSingle) {
                val validSingle = listOfNotNull(left, right, caseUnit).firstOrNull { it.percent != null }
                BatteryStatus(single = validSingle ?: s.battery.single)
            } else {
                BatteryStatus(
                    left = mergeBud(left, s.battery.left),
                    right = mergeBud(right, s.battery.right),
                    case = caseUnit ?: s.battery.case,
                )
            }
            s.copy(battery = battery)
        }
    }

    private fun applyHandshakeBitmap(p: ByteArray) {
        fun hasBit(bit: Int): Boolean {
            val idx = 1 + bit / 8
            if (idx >= p.size) return false
            return ((p[idx].toInt() and 0xFF) ushr (bit % 8)) and 1 == 1
        }
        val canKeyFn = hasBit(3)
        val canWear = hasBit(4)
        val canFind = hasBit(5)
        val canAnc = hasBit(8)
        val canEq = hasBit(10)
        val canDual = hasBit(29)
        val canCustomEq = hasBit(34)
        val canBassLevel = hasBit(38)
        supportsWearBit = canWear
        supportsDualBit = canDual
        supportsBassWaveBit = canBassLevel
        _state.update { s ->
            s.copy(
                capabilities = s.capabilities.copy(
                    hasAnc = s.capabilities.hasAnc && canAnc,
                    hasTransparency = s.capabilities.hasTransparency && canAnc,
                    supportedAncSubModes = if (s.capabilities.hasAnc && canAnc) ancProfile.subModes else emptyList(),
                    hasFindMyBuds = canFind,
                    hasWearDetection = canWear,
                    hasDualConnection = canDual && !dualWriteRejected,
                    hasHardwareEq = canEq,
                    hasCustomHardwareEq = canCustomEq,
                    hasBassWave = canBassLevel && !bassWaveWriteRejected,
                    hasTouchCustomization = s.capabilities.hasTouchCustomization && canKeyFn,
                ),
            )
        }
    }

    private fun applyWearingPairs(p: ByteArray, offset: Int) {
        if (offset >= p.size) return
        val count = p[offset].toInt() and 0xFF
        var leftIn: Boolean? = null
        var rightIn: Boolean? = null
        var leftPlacement: BudPlacement? = null
        var rightPlacement: BudPlacement? = null
        for (i in 0 until count) {
            val off = offset + 1 + i * 2
            if (off + 1 >= p.size) break
            val comp = p[off].toInt() and 0xFF
            val st = p[off + 1].toInt() and 0x07
            // OPOv1 0x8109 wearing enum: 1 = InBox/InCase, 2 = InEar, 3 = OutOfEar (not a bitmask!).
            val (inEar, placement) = when (st) {
                1 -> false to BudPlacement.IN_OPEN_CASE
                2 -> true to BudPlacement.IN_EAR
                3 -> false to BudPlacement.OUT_OF_EAR
                else -> null to BudPlacement.UNKNOWN
            }
            if (comp == 1) {
                if (inEar != null) leftIn = inEar
                if (placement != BudPlacement.UNKNOWN) leftPlacement = placement
            }
            if (comp == 2) {
                if (inEar != null) rightIn = inEar
                if (placement != BudPlacement.UNKNOWN) rightPlacement = placement
            }
        }
        _state.update {
            it.copy(
                leftWorn = leftIn ?: it.leftWorn,
                rightWorn = rightIn ?: it.rightWorn,
                battery = it.battery.copy(
                    left = if (leftPlacement != null) it.battery.left.copy(placement = leftPlacement) else it.battery.left,
                    right = if (rightPlacement != null) it.battery.right.copy(placement = rightPlacement) else it.battery.right,
                ),
            )
        }
    }

    private fun applyFeaturePairs(p: ByteArray, offset: Int, isFullSnapshot: Boolean) {
        if (offset >= p.size) return
        val count = p[offset].toInt() and 0xFF
        val pairs = ArrayList<Pair<Int, Boolean>>(count)
        val returnedIds = mutableSetOf<Int>()
        for (i in 0 until count) {
            val at = offset + 1 + i * 2
            if (at + 1 >= p.size) break
            val id = p[at].toInt() and 0xFF
            val on = (p[at + 1].toInt() and 0xFF) != 0
            returnedIds += id
            pairs += id to on
        }
        val game6On = pairs.any { it.first == OpoCommands.FEAT_GAME_MODE && it.second }
        val game28On = pairs.any { it.first == OpoCommands.FEAT_GAME_MODE_MAIN && it.second }
        if (game6On) {
            activeGameFeatureId = OpoCommands.FEAT_GAME_MODE
        } else if (game28On || (OpoCommands.FEAT_GAME_MODE !in returnedIds && OpoCommands.FEAT_GAME_MODE_MAIN in returnedIds)) {
            activeGameFeatureId = OpoCommands.FEAT_GAME_MODE_MAIN
        }
        _state.update { current ->
            var next = current
            for ((id, on) in pairs) {
                next = when (id) {
                    OpoCommands.FEAT_SPATIAL_SOUND -> {
                        val expectedSpatial = pendingSpatialVerify
                        if (expectedSpatial != null) {
                            pendingSpatialVerify = null
                            if (on != expectedSpatial) spatialWriteRejected = true
                        }
                        val allowSpatial = !spatialDisabledByModel && !spatialWriteRejected
                        next.copy(
                            spatialAudio = if (allowSpatial) on else false,
                            capabilities = next.capabilities.copy(hasSpatialAudio = allowSpatial),
                        )
                    }
                    OpoCommands.FEAT_GAME_MODE, OpoCommands.FEAT_GAME_MODE_MAIN -> {
                        if (id == activeGameFeatureId || activeGameFeatureId !in returnedIds) {
                            next.copy(
                                lowLatency = on,
                                capabilities = next.capabilities.copy(hasLowLatency = true),
                            )
                        } else {
                            next
                        }
                    }
                    OpoCommands.FEAT_AUTO_PLAY_PAUSE -> {
                        val allowWear = supportsWearBit ?: true
                        next.copy(
                            wearDetection = if (allowWear) on else false,
                            capabilities = next.capabilities.copy(hasWearDetection = allowWear),
                        )
                    }
                    OpoCommands.FEAT_DUAL_DEVICE -> {
                        if (pendingDualVerify) {
                            pendingDualVerify = false
                            if (!on) dualWriteRejected = true
                        }
                        val allowDual = (supportsDualBit ?: true) && !dualWriteRejected
                        next.copy(
                            dualConnection = if (allowDual) on else false,
                            capabilities = next.capabilities.copy(hasDualConnection = allowDual),
                        )
                    }
                    OpoCommands.FEAT_BASSWAVE -> {
                        if (pendingBassWaveVerify) {
                            pendingBassWaveVerify = false
                            if (!on) bassWaveWriteRejected = true
                        }
                        val allowBass = (supportsBassWaveBit ?: true) && !bassWaveWriteRejected
                        next.copy(
                            bassWaveEnabled = if (allowBass) on else false,
                            capabilities = next.capabilities.copy(hasBassWave = allowBass),
                        )
                    }
                    else -> next
                }
            }
            if (isFullSnapshot && returnedIds.isNotEmpty()) {
                next = next.copy(
                    capabilities = next.capabilities.copy(
                        hasSpatialAudio = !spatialDisabledByModel &&
                            !spatialWriteRejected &&
                            (OpoCommands.FEAT_SPATIAL_SOUND in returnedIds),
                        hasLowLatency = OpoCommands.FEAT_GAME_MODE in returnedIds || OpoCommands.FEAT_GAME_MODE_MAIN in returnedIds,
                        hasWearDetection = (OpoCommands.FEAT_AUTO_PLAY_PAUSE in returnedIds) && (supportsWearBit ?: true),
                        hasDualConnection = (OpoCommands.FEAT_DUAL_DEVICE in returnedIds) &&
                            (supportsDualBit ?: true) &&
                            !dualWriteRejected,
                        hasBassWave = (OpoCommands.FEAT_BASSWAVE in returnedIds) &&
                            (supportsBassWaveBit ?: true) &&
                            !bassWaveWriteRejected,
                    ),
                )
            }
            next
        }
    }

    private fun applyEqMode(modeId: Int) {
        val presets = _state.value.eqPresets
        val matchedId = presets.firstOrNull { it.id == modeId }?.id
            ?: legacyEqModeIds.indexOf(modeId).takeIf { it >= 0 }?.let { idx ->
                when (modeId) {
                    11 -> presets.firstOrNull { it.name.equals("Balanced", ignoreCase = true) }?.id
                    12 -> presets.firstOrNull { it.name.equals("Serenade", ignoreCase = true) }?.id
                    13 -> presets.firstOrNull { it.name.equals("Bold", ignoreCase = true) }?.id ?: idx
                    14 -> presets.firstOrNull { it.name.equals("Bass", ignoreCase = true) }?.id
                    else -> idx
                }
            }
        _state.update { it.copy(activeEqPresetId = matchedId) }
    }

    private fun parseCustomEqList(p: ByteArray) {
        if (p.size < 2 || p[0].toInt() != 0) return
        val count = p[1].toInt() and 0xFF
        var o = 2
        repeat(count) {
            if (o + 5 > p.size) return
            val flag = p[o].toInt() and 0xFF
            val tag = p.copyOfRange(o + 1, o + 3)
            val id = p[o + 3].toInt() and 0xFF
            val nameLen = p[o + 4].toInt() and 0xFF
            o += 5
            if (o + nameLen + 1 > p.size) return
            o += nameLen
            val bandsCount = p[o].toInt() and 0xFF
            o += 1
            if (o + bandsCount * 3 > p.size) return
            val freqs = mutableListOf<Int>()
            val bands = mutableListOf<EqBand>()
            repeat(bandsCount) {
                val f = (p[o].toInt() and 0xFF) or ((p[o + 1].toInt() and 0xFF) shl 8)
                val g = p[o + 2].toInt().toFloat()
                freqs += f
                bands += EqBand(freqHz = f, gainDb = g)
                o += 3
            }
            if (flag == 1 || customPresetId == 0) {
                hasReceivedCustomEq = true
                customPresetId = id
                customPresetTag = tag
                if (freqs.isNotEmpty()) customFreqs = freqs
                if (bands.isNotEmpty()) {
                    _state.update { it.copy(customEqBands = bands) }
                }
            }
        }
    }

    private fun parseKeyFunctions(p: ByteArray) {
        val count = p[1].toInt() and 0xFF
        if (count == 0 || 2 + count * 4 > p.size) return
        keyFnEntries.clear()
        val mappings = LinkedHashMap<TouchGesture, TouchAction>()
        for (i in 0 until count) {
            val base = 2 + i * 4
            val entry = intArrayOf(
                p[base].toInt() and 0xFF,
                p[base + 1].toInt() and 0xFF,
                p[base + 2].toInt() and 0xFF,
                p[base + 3].toInt() and 0xFF,
            )
            keyFnEntries += entry
            val gesture = opoSlotToGesture(entry[0], entry[1], entry[2]) ?: continue
            mappings[gesture] = opoFnToAction(entry[3])
        }
        if (mappings.isNotEmpty()) {
            _state.update { s ->
                s.copy(
                    touchMappings = mappings,
                    capabilities = s.capabilities.copy(
                        hasTouchCustomization = true,
                        supportedTouchGestures = mappings.keys.toList(),
                        supportedTouchActions = listOfNotNull(
                            TouchAction.NONE,
                            TouchAction.PLAY_PAUSE,
                            TouchAction.PREV_TRACK,
                            TouchAction.NEXT_TRACK,
                            TouchAction.VOLUME_UP,
                            TouchAction.VOLUME_DOWN,
                            TouchAction.VOICE_ASSISTANT,
                            TouchAction.NOISE_CONTROL.takeIf { s.capabilities.hasAnc },
                            TouchAction.LOW_LATENCY,
                        ),
                    ),
                )
            }
        }
    }

    private fun applyAncMask(raw: Int) {
        val offExact = 1 shl ancProfile.offBit
        val (mode, sub) = when {
            raw == offExact -> NoiseMode.OFF to _state.value.ancSubMode
            ancProfile.offBit == 0 && (raw and ancProfile.offReportMask) != 0 -> NoiseMode.OFF to _state.value.ancSubMode
            (raw and ancProfile.transReportMask) != 0 -> NoiseMode.TRANSPARENCY to _state.value.ancSubMode
            (raw and 0x0880) != 0 -> NoiseMode.ANC to AncSubMode.ADAPTIVE
            (raw and 0x0040) != 0 -> NoiseMode.ANC to AncSubMode.LOW
            (raw and 0x0020) != 0 -> NoiseMode.ANC to AncSubMode.MID
            (raw and 0x0010) != 0 -> NoiseMode.ANC to AncSubMode.HIGH
            raw != 0 -> NoiseMode.ANC to _state.value.ancSubMode
            else -> NoiseMode.OFF to _state.value.ancSubMode
        }
        _state.update {
            it.copy(
                noiseMode = mode,
                ancSubMode = sub,
                capabilities = it.capabilities.copy(
                    hasAnc = true,
                    hasTransparency = true,
                    supportedAncSubModes = ancProfile.subModes,
                ),
            )
        }
    }

    private fun readLeInt(p: ByteArray, from: Int): Int {
        var value = 0
        val end = minOf(p.size, from + 4)
        for (i in end - 1 downTo from) {
            value = (value shl 8) or (p[i].toInt() and 0xFF)
        }
        return value
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = synchronized(ioLock) { when (action) {
        is ProtocolAction.SetNoiseMode -> {
            val targetSub = action.subMode ?: _state.value.ancSubMode
            val bit = when (action.mode) {
                NoiseMode.OFF -> ancProfile.offBit
                NoiseMode.TRANSPARENCY -> ancProfile.transBit
                NoiseMode.ANC -> when (targetSub) {
                    AncSubMode.HIGH -> ancProfile.highBit ?: ancProfile.genericAncBit
                    AncSubMode.MID -> ancProfile.midBit ?: ancProfile.genericAncBit
                    AncSubMode.LOW -> ancProfile.lowBit ?: ancProfile.genericAncBit
                    AncSubMode.ADAPTIVE -> ancProfile.adaptiveBit ?: ancProfile.genericAncBit
                    else -> ancProfile.genericAncBit
                }
            }
            _state.update {
                it.copy(
                    noiseMode = action.mode,
                    ancSubMode = targetSub,
                )
            }
            val payload = ByteArray(2 + bit / 8 + 1).apply {
                this[0] = 0x01
                this[1] = 0x01
                this[2 + bit / 8] = (1 shl (bit % 8)).toByte()
            }
            listOf(OpoCommands.buildPacket(OpoCommands.CMD_SET_ANC, nextSeq(), payload))
        }

        is ProtocolAction.SetEqPreset -> {
            val presets = _state.value.eqPresets
            val slot = presets.firstOrNull { it.id == action.presetId }?.id
                ?: presets.firstOrNull()?.id
                ?: action.presetId
            _state.update { it.copy(activeEqPresetId = slot) }
            listOf(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_SET_EQ,
                    nextSeq(),
                    byteArrayOf(slot.toByte()),
                ),
            )
        }

        is ProtocolAction.SetCustomEq -> {
            val paddedGains = List(customFreqs.size) { i ->
                action.gainsDb.getOrElse(i) { 0f }.roundToInt().coerceIn(-6, 6)
            }
            _state.update {
                it.copy(
                    customEqBands = customFreqs.mapIndexed { i, freq ->
                        EqBand(freqHz = freq, gainDb = paddedGains[i].toFloat())
                    },
                )
            }
            val name = "OpenBuds".toByteArray(Charsets.UTF_8)
            val out = ArrayList<Byte>(16 + customFreqs.size * 3)
            out += (if (customPresetId == 0) 0x01 else 0x02).toByte()
            out += customPresetTag.toList()
            out += customPresetId.toByte()
            out += name.size.toByte()
            out += name.toList()
            out += customFreqs.size.toByte()
            for (i in customFreqs.indices) {
                val freq = customFreqs[i]
                out += (freq and 0xFF).toByte()
                out += ((freq ushr 8) and 0xFF).toByte()
                out += paddedGains[i].toByte()
            }
            listOf(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_SAVE_CUSTOM_EQ,
                    nextSeq(),
                    out.toByteArray(),
                ),
            )
        }

        is ProtocolAction.SetSpatialAudio -> {
            pendingSpatialVerify = action.enabled
            _state.update { it.copy(spatialAudio = action.enabled) }
            listOf(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_SET_FEATURE,
                    nextSeq(),
                    byteArrayOf(
                        OpoCommands.FEAT_SPATIAL_SOUND.toByte(),
                        if (action.enabled) 0x01 else 0x00,
                    ),
                ),
            )
        }

        is ProtocolAction.SetLowLatency -> {
            _state.update { it.copy(lowLatency = action.enabled) }
            listOf(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_SET_FEATURE,
                    nextSeq(),
                    byteArrayOf(
                        activeGameFeatureId.toByte(),
                        if (action.enabled) 0x01 else 0x00,
                    ),
                ),
            )
        }

        is ProtocolAction.SetWearDetection -> {
            _state.update { it.copy(wearDetection = action.enabled) }
            listOf(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_SET_FEATURE,
                    nextSeq(),
                    byteArrayOf(
                        OpoCommands.FEAT_AUTO_PLAY_PAUSE.toByte(),
                        if (action.enabled) 0x01 else 0x00,
                    ),
                ),
            )
        }

        is ProtocolAction.RingEarbuds -> {
            val ringing = action.left || action.right
            listOf(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_FIND_BUDS,
                    nextSeq(),
                    byteArrayOf(if (ringing) 0x01 else 0x00),
                ),
            )
        }

        ProtocolAction.RefreshBattery -> listOf(
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_BATTERY, 0xF0),
        )

        ProtocolAction.RefreshAll -> {
            val cmds = mutableListOf(
                OpoCommands.buildPacket(OpoCommands.CMD_QUERY_BATTERY, 0xF0),
                OpoCommands.buildPacket(OpoCommands.CMD_QUERY_EQ, nextSeq()),
                OpoCommands.buildPacket(
                    OpoCommands.CMD_QUERY_STATUS,
                    nextSeq(),
                    byteArrayOf(
                        0x06,
                        OpoCommands.FEAT_AUTO_PLAY_PAUSE.toByte(),
                        OpoCommands.FEAT_GAME_MODE.toByte(),
                        OpoCommands.FEAT_GAME_MODE_MAIN.toByte(),
                        OpoCommands.FEAT_DUAL_DEVICE.toByte(),
                        OpoCommands.FEAT_SPATIAL_SOUND.toByte(),
                        OpoCommands.FEAT_BASSWAVE.toByte(),
                    ),
                ),
            )
            if (_state.value.capabilities.hasAnc) {
                cmds += OpoCommands.buildPacket(
                    OpoCommands.CMD_QUERY_ANC,
                    nextSeq(),
                    byteArrayOf(0x01, 0x01),
                )
            }
            cmds
        }

        is ProtocolAction.SetTouchMapping -> {
            val slot = gestureToOpoSlot(action.gesture)
            val fn = actionToOpoFn(action.action)
            if (keyFnEntries.isEmpty() || slot == null || fn == null) {
                emptyList()
            } else {
                val matchedEntries = mutableListOf<IntArray>()
                for (entry in keyFnEntries) {
                    if (entry[0] == slot.first && entry[1] == 0x01 && entry[2] == slot.second) {
                        entry[3] = fn
                        matchedEntries += entry
                    }
                }
                if (matchedEntries.isEmpty()) {
                    emptyList()
                } else {
                    _state.update { it.copy(touchMappings = it.touchMappings + (action.gesture to action.action)) }
                    // realme Link (TLHeadsetConnectionImp.N5) sends only the single changed entry (count=1);
                    // sending the trailing 0x04 both-buds slot in a full-table write leaves T100 hardware gestures unchanged.
                    val entriesToSend = if (isRealmeProduct(detectedPidHex, _state.value.modelName, initialBrand)) {
                        matchedEntries
                    } else {
                        keyFnEntries
                    }
                    val payload = ByteArray(1 + entriesToSend.size * 4).apply {
                        this[0] = entriesToSend.size.toByte()
                        entriesToSend.forEachIndexed { idx, e ->
                            val base = 1 + idx * 4
                            this[base] = e[0].toByte()
                            this[base + 1] = e[1].toByte()
                            this[base + 2] = e[2].toByte()
                            this[base + 3] = e[3].toByte()
                        }
                    }
                    listOf(OpoCommands.buildPacket(OpoCommands.CMD_SET_KEY_FUNCTION, nextSeq(), payload))
                }
            }
        }

        is ProtocolAction.SetBassWave -> {
            val frames = mutableListOf<ByteArray>()
            action.enabled?.let { en ->
                pendingBassWaveVerify = en
                _state.update { it.copy(bassWaveEnabled = en) }
                frames += OpoCommands.buildPacket(
                    OpoCommands.CMD_SET_FEATURE,
                    nextSeq(),
                    byteArrayOf(OpoCommands.FEAT_BASSWAVE.toByte(), if (en) 0x01 else 0x00),
                )
            }
            action.level?.let { rawLvl ->
                val clamped = rawLvl.coerceIn(-5, 5)
                _state.update { it.copy(bassWaveLevel = clamped) }
                frames += OpoCommands.buildPacket(
                    OpoCommands.CMD_SET_BASSWAVE_LEVEL,
                    nextSeq(),
                    byteArrayOf(0xFB.toByte(), 0x05, clamped.toByte()),
                )
            }
            frames
        }

        is ProtocolAction.SetDualConnection -> {
            pendingDualVerify = action.enabled
            _state.update { it.copy(dualConnection = action.enabled) }
            listOf(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_SET_FEATURE,
                    nextSeq(),
                    byteArrayOf(
                        OpoCommands.FEAT_DUAL_DEVICE.toByte(),
                        if (action.enabled) 0x01 else 0x00,
                    ),
                ),
            )
        }

        is ProtocolAction.SetSpatialHeadTracking -> emptyList()
    } }

    override fun onHandshakeTimeout() {
        _state.update { it.copy(capabilities = DeviceCapabilities()) }
    }

    override fun buildReadBack(action: ProtocolAction): List<ByteArray> = synchronized(ioLock) { when (action) {
        is ProtocolAction.SetEqPreset -> listOf(OpoCommands.buildPacket(OpoCommands.CMD_QUERY_EQ, nextSeq()))
        is ProtocolAction.SetCustomEq -> listOf(
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_EQ_ALL, nextSeq()),
        )
        is ProtocolAction.SetSpatialAudio,
        is ProtocolAction.SetLowLatency,
        is ProtocolAction.SetWearDetection,
        is ProtocolAction.SetDualConnection,
        is ProtocolAction.SetBassWave,
        -> buildList {
            if (action is ProtocolAction.SetBassWave && action.level != null) {
                add(OpoCommands.buildPacket(OpoCommands.CMD_QUERY_BASSWAVE_LEVEL, nextSeq()))
            }
            add(
                OpoCommands.buildPacket(
                    OpoCommands.CMD_QUERY_STATUS,
                    nextSeq(),
                    byteArrayOf(
                        0x06,
                        OpoCommands.FEAT_AUTO_PLAY_PAUSE.toByte(),
                        OpoCommands.FEAT_GAME_MODE.toByte(),
                        OpoCommands.FEAT_GAME_MODE_MAIN.toByte(),
                        OpoCommands.FEAT_DUAL_DEVICE.toByte(),
                        OpoCommands.FEAT_SPATIAL_SOUND.toByte(),
                        OpoCommands.FEAT_BASSWAVE.toByte(),
                    ),
                ),
            )
        }
        is ProtocolAction.SetNoiseMode -> listOf(
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_ANC, nextSeq(), byteArrayOf(0x01, 0x01)),
        )
        is ProtocolAction.SetTouchMapping -> listOf(
            OpoCommands.buildPacket(OpoCommands.CMD_QUERY_KEY_FUNCTION, nextSeq()),
        )
        else -> emptyList()
    } }

    private fun inferEqPresets(
        pidHex: String?,
        name: String,
        brand: String = initialBrand,
    ): List<EqPreset> = when (pidHex) {
        "050414" -> emptyList()
        "066814", "063C14" -> listOf(
            EqPreset(0, "Balanced"),
            EqPreset(1, "Serenade"),
            EqPreset(2, "Bass"),
        )
        "065414", "067014" -> listOf(
            EqPreset(0, "Balanced"),
            EqPreset(1, "Bass"),
            EqPreset(2, "Serenade"),
        )
        "064414" -> listOf(
            EqPreset(3, "Balanced"),
            EqPreset(4, "Bass"),
            EqPreset(5, "Serenade"),
        )
        else -> {
            val n = name.lowercase()
            when {
                isRealmeProduct(pidHex, name, brand) -> listOf(
                    EqPreset(0, "Nature Balance"),
                    EqPreset(1, "Bass Boost+"),
                    EqPreset(2, "Clear Vocals"),
                    EqPreset(3, "Clear Bass"),
                )
                n.contains("nord buds 4 pro") || n.contains("buds 3") && !n.contains("nord") -> listOf(
                    EqPreset(0, "Balanced"),
                    EqPreset(1, "Serenade"),
                    EqPreset(2, "Bass"),
                )
                n.contains("nord buds 4") || n.contains("buds 4") -> listOf(
                    EqPreset(0, "Balanced"),
                    EqPreset(1, "Bass"),
                    EqPreset(2, "Serenade"),
                )
                else -> listOf(
                    EqPreset(0, "Balanced"),
                    EqPreset(1, "Serenade"),
                    EqPreset(2, "Bold"),
                    EqPreset(3, "Bass"),
                )
            }
        }
    }

    private fun inferDefaultEqBands(pidHex: String?, name: String): List<Int> {
        val tenBand = pidHex == "066814" || pidHex == "067014" || name.contains("nord buds 4", ignoreCase = true)
        return if (tenBand) {
            listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        } else {
            listOf(62, 250, 1000, 4000, 8000, 16000)
        }
    }

    private fun inferAncProfile(
        pidHex: String?,
        name: String,
        isNeck: Boolean,
        hasAnc: Boolean,
    ): OpoAncProfile {
        if (!hasAnc) return OpoAncProfile(highBit = null, midBit = null, lowBit = null, adaptiveBit = null)
        return when (pidHex) {
            // Buds 4 & Enco X4 have dedicated slot 11 Adaptive in addition to High/Mid/Low.
            "065414", "06EC10" -> OpoAncProfile(highBit = 4, midBit = 5, lowBit = 6, adaptiveBit = 11)
            // Buds 3, Buds Pro 3, Nord Buds 3 Pro, Nord Buds 4, Nord Buds 4 Pro: Smart/Adaptive on slot 7.
            "063C14", "064014", "064414", "066814", "067014" -> OpoAncProfile(highBit = 4, midBit = 5, lowBit = 6, adaptiveBit = 7)
            // Nord Buds 2 swaps Off=1 and ANC=0 without intensity sub-modes.
            "062414" -> OpoAncProfile(offBit = 1, genericAncBit = 0, transBit = 2, highBit = null, midBit = null, lowBit = null, adaptiveBit = null, offReportMask = 0x0002)
            // Single-level ANC neckbands / models (Z2 ANC, Z3, Air4s)
            "050C14", "051014", "06F010" -> OpoAncProfile(highBit = null, midBit = null, lowBit = null, adaptiveBit = null)
            else -> {
                val n = name.lowercase()
                when {
                    isNeck || n.contains("nord buds 2") -> OpoAncProfile(highBit = null, midBit = null, lowBit = null, adaptiveBit = null)
                    n.contains("buds 4") && !n.contains("nord") -> OpoAncProfile(highBit = 4, midBit = 5, lowBit = 6, adaptiveBit = 11)
                    else -> OpoAncProfile(highBit = 4, midBit = 5, lowBit = 6, adaptiveBit = 7)
                }
            }
        }
    }

    private fun isRealmeProduct(pidHex: String?, name: String, brand: String): Boolean =
        pidHex in REALME_PIDS ||
            (pidHex != null && (pidHex.endsWith("12") || pidHex.endsWith("52"))) ||
            brand.equals("realme", ignoreCase = true) ||
            name.contains("realme", ignoreCase = true)

    private fun opoSlotToGesture(dev: Int, btn: Int, act: Int): TouchGesture? {
        if (btn != 0x01) return null
        return when (dev to act) {
            1 to 1 -> TouchGesture.SINGLE_LEFT
            2 to 1 -> TouchGesture.SINGLE_RIGHT
            1 to 2 -> TouchGesture.DOUBLE_LEFT
            2 to 2 -> TouchGesture.DOUBLE_RIGHT
            1 to 3 -> TouchGesture.TRIPLE_LEFT
            2 to 3 -> TouchGesture.TRIPLE_RIGHT
            1 to 4 -> TouchGesture.LONG_PRESS_LEFT
            2 to 4 -> TouchGesture.LONG_PRESS_RIGHT
            else -> null
        }
    }

    private fun gestureToOpoSlot(gesture: TouchGesture): Pair<Int, Int>? = when (gesture) {
        TouchGesture.SINGLE_LEFT -> 1 to 1
        TouchGesture.SINGLE_RIGHT -> 2 to 1
        TouchGesture.DOUBLE_LEFT -> 1 to 2
        TouchGesture.DOUBLE_RIGHT -> 2 to 2
        TouchGesture.TRIPLE_LEFT -> 1 to 3
        TouchGesture.TRIPLE_RIGHT -> 2 to 3
        TouchGesture.LONG_PRESS_LEFT -> 1 to 4
        TouchGesture.LONG_PRESS_RIGHT -> 2 to 4
    }

    private fun opoFnToAction(fn: Int): TouchAction = when (fn) {
        0x01 -> TouchAction.PLAY_PAUSE
        0x03 -> TouchAction.VOICE_ASSISTANT
        0x05 -> TouchAction.PREV_TRACK
        0x06 -> TouchAction.NEXT_TRACK
        0x08 -> TouchAction.NOISE_CONTROL
        0x0B -> TouchAction.VOLUME_UP
        0x0C -> TouchAction.VOLUME_DOWN
        0x11 -> TouchAction.LOW_LATENCY
        else -> TouchAction.NONE
    }

    private fun actionToOpoFn(action: TouchAction): Int? = when (action) {
        TouchAction.NONE -> 0x00
        TouchAction.PLAY_PAUSE -> 0x01
        TouchAction.VOICE_ASSISTANT -> 0x03
        TouchAction.PREV_TRACK -> 0x05
        TouchAction.NEXT_TRACK -> 0x06
        TouchAction.NOISE_CONTROL -> 0x08
        TouchAction.VOLUME_UP -> 0x0B
        TouchAction.VOLUME_DOWN -> 0x0C
        TouchAction.LOW_LATENCY -> 0x11
        else -> null
    }

    companion object {
        private val NO_SPATIAL_PIDS = setOf("060020", "061412", "062812")
        private val REALME_PIDS = setOf("060020", "061412", "062812", "066012", "067852")
    }
}
