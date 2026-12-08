// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.demo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.AncSubMode
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.EarbudDriver
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.EqBand
import org.openbuds.protocol.EqPreset
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.TouchAction
import org.openbuds.protocol.TouchGesture
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.boat.BoatBesDriver
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.catalog.ModelSpec

/**
 * Virtual [EarbudDriver] for UI preview & automated testing without physical Bluetooth hardware.
 * Replaces duplicated `applyDemoAction` state transitions inside `EarbudsConnectionManager`.
 */
class DemoDriver(initialState: EarbudState) : EarbudDriver {
    override val driverName: String = "Virtual Demo Driver"

    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = emptyList()
    override fun onPoll(): List<ByteArray> = emptyList()
    override fun onBytesReceived(bytes: ByteArray): Boolean = false

    override fun buildCommand(action: ProtocolAction): List<ByteArray> {
        _state.update { st ->
            when (action) {
                is ProtocolAction.SetNoiseMode -> st.copy(
                    noiseMode = action.mode,
                    ancSubMode = action.subMode ?: st.ancSubMode,
                    ancLevel = if (action.mode == NoiseMode.ANC) action.level ?: st.ancLevel else st.ancLevel,
                    transparencyLevel = if (action.mode == NoiseMode.TRANSPARENCY) {
                        action.level ?: st.transparencyLevel
                    } else {
                        st.transparencyLevel
                    },
                )
                is ProtocolAction.SetLowLatency -> st.copy(lowLatency = action.enabled)
                is ProtocolAction.SetWearDetection -> st.copy(wearDetection = action.enabled)
                is ProtocolAction.SetSpatialAudio -> st.copy(spatialAudio = action.enabled)
                is ProtocolAction.SetSpatialHeadTracking -> st.copy(spatialHeadTracking = action.enabled)
                is ProtocolAction.SetBassWave -> st.copy(
                    bassWaveEnabled = action.enabled ?: st.bassWaveEnabled,
                    bassWaveLevel = action.level?.coerceIn(-5, 5) ?: st.bassWaveLevel,
                )
                is ProtocolAction.SetDualConnection -> st.copy(dualConnection = action.enabled)
                is ProtocolAction.SetTouchMapping -> st.copy(
                    touchMappings = st.touchMappings + (action.gesture to action.action),
                )
                is ProtocolAction.SetEqPreset -> {
                    val preset = st.eqPresets.firstOrNull { it.id == action.presetId }
                    val updatedBands = if (preset != null && preset.gainsDb.size == st.customEqBands.size) {
                        st.customEqBands.mapIndexed { i, b -> b.copy(gainDb = preset.gainsDb[i]) }
                    } else {
                        st.customEqBands
                    }
                    st.copy(activeEqPresetId = action.presetId, customEqBands = updatedBands)
                }
                is ProtocolAction.SetCustomEq -> st.copy(
                    activeEqPresetId = 5,
                    customEqBands = st.customEqBands.mapIndexed { i, b ->
                        b.copy(gainDb = action.gainsDb.getOrElse(i) { b.gainDb })
                    },
                )
                else -> st
            }
        }
        return emptyList()
    }

    companion object {
        fun forCatalogModel(spec: ModelSpec): DemoDriver {
            val caps = if (spec.driverFamily != DriverFamily.UNIVERSAL_ONLY &&
                spec.driverFamily != DriverFamily.CHIPSET_PROBE
            ) {
                spec.toCapabilities(BoatBesDriver.SUPPORTED_GESTURES, BoatBesDriver.SUPPORTED_ACTIONS)
            } else {
                DeviceCapabilities(hasFindMyBuds = true)
            }
            val battery = if (spec.singleUnitBattery) {
                BatteryStatus(single = BatteryUnit(86))
            } else {
                BatteryStatus(
                    left = BatteryUnit(90),
                    right = BatteryUnit(85),
                    case = BatteryUnit(70, charging = true),
                )
            }
            return DemoDriver(
                EarbudState(
                    connected = true,
                    deviceName = spec.modelName,
                    brand = spec.brand,
                    modelName = "${spec.modelName} (${spec.chipset})",
                    protocolName = "${spec.protocolId.uppercase()} (Catalog Demo)",
                    battery = battery,
                    noiseMode = if (caps.hasAnc) NoiseMode.ANC else NoiseMode.OFF,
                    ancSubMode = caps.supportedAncSubModes.firstOrNull() ?: AncSubMode.HIGH,
                    lowLatency = caps.hasLowLatency,
                    wearDetection = caps.hasWearDetection,
                    leftWorn = if (caps.hasWearDetection) true else null,
                    rightWorn = if (caps.hasWearDetection) true else null,
                    spatialAudio = caps.hasSpatialAudio,
                    spatialHeadTracking = caps.hasSpatialHeadTracking,
                    touchMappings = if (caps.hasTouchCustomization) {
                        mapOf(
                            TouchGesture.SINGLE_LEFT to TouchAction.PLAY_PAUSE,
                            TouchGesture.SINGLE_RIGHT to TouchAction.PLAY_PAUSE,
                            TouchGesture.DOUBLE_LEFT to TouchAction.PREV_TRACK,
                            TouchGesture.DOUBLE_RIGHT to TouchAction.NEXT_TRACK,
                            TouchGesture.TRIPLE_LEFT to TouchAction.VOICE_ASSISTANT,
                            TouchGesture.TRIPLE_RIGHT to TouchAction.LOW_LATENCY,
                            TouchGesture.LONG_PRESS_LEFT to if (caps.hasAnc) TouchAction.NOISE_CONTROL else TouchAction.SPATIAL_AUDIO,
                            TouchGesture.LONG_PRESS_RIGHT to if (caps.hasAnc) TouchAction.NOISE_CONTROL else TouchAction.SPATIAL_AUDIO,
                        )
                    } else {
                        emptyMap()
                    },
                    eqPresets = if (caps.hasHardwareEq) BoatBesDriver.BES_EQ_PRESETS else emptyList(),
                    activeEqPresetId = if (caps.hasHardwareEq) 0 else null,
                    customEqBands = if (caps.hasCustomHardwareEq) {
                        BoatBesDriver.BES_EQ_FREQS_HZ.map { EqBand(it, 0f) }
                    } else {
                        emptyList()
                    },
                    formFactor = spec.ui.formFactor,
                    accentHex = spec.ui.accentHex,
                    capabilities = caps,
                ),
            )
        }

        fun forFamily(family: DriverFamily): DemoDriver {
            val catalog = DeviceCatalogParser.loadBundled()
            return when (family) {
                DriverFamily.NOTHING_CMF -> forCatalogModel(
                    catalog.findModel("CMF Buds Pro 2") ?: ModelSpec(
                        id = "cmf_buds_pro_2",
                        brand = "CMF by Nothing",
                        modelName = "CMF Buds Pro 2",
                        protocolId = "nothing_spp",
                        driverFamily = DriverFamily.NOTHING_CMF,
                        features = listOf("anc", "ambient", "anc_levels", "equalizer", "custom_eq", "low_latency", "in_ear_detection"),
                    ),
                )
                DriverFamily.JABRA_GNP, DriverFamily.JABRA_GAIA -> DemoDriver(
                    EarbudState(
                        connected = true,
                        deviceName = "Jabra Elite 10",
                        brand = "Jabra",
                        modelName = "Jabra Elite 10 (PID 11846)",
                        firmware = "1.2.4",
                        protocolName = "Jabra GNP (Demo)",
                        battery = BatteryStatus(left = BatteryUnit(92), right = BatteryUnit(90), case = BatteryUnit(75)),
                        noiseMode = NoiseMode.ANC,
                        ancLevel = 4,
                        transparencyLevel = 3,
                        eqPresets = listOf(EqPreset(0, "Jabra Default"), EqPreset(1, "Voice"), EqPreset(2, "Bass Boost")),
                        activeEqPresetId = 0,
                        customEqBands = listOf(60, 250, 1000, 4000, 12000).map { EqBand(it, 0f) },
                        formFactor = UiFormFactor.TWS_COMPACT,
                        accentHex = "#FFE600",
                        capabilities = DeviceCapabilities(
                            hasAnc = true,
                            hasTransparency = true,
                            maxAncLevel = 5,
                            maxTransparencyLevel = 5,
                            hasSpatialAudio = true,
                            hasSpatialHeadTracking = true,
                            hasHardwareEq = true,
                            hasCustomHardwareEq = true,
                            hasFindMyBuds = true,
                        ),
                    ),
                )
                DriverFamily.ONEPLUS_OPO -> forCatalogModel(
                    ModelSpec(
                        id = "oneplus_bullets_wireless_z3",
                        brand = "OnePlus",
                        modelName = "OnePlus Bullets Wireless Z3",
                        series = "Bullets Wireless",
                        chipset = "OnePlus OPOv1",
                        protocolId = "oneplus_opo",
                        driverFamily = DriverFamily.ONEPLUS_OPO,
                        features = listOf("equalizer", "custom_eq", "spatial_audio", "find_my_buds"),
                        singleUnitBattery = true,
                        ui = org.openbuds.protocol.catalog.ModelUiSpec(
                            formFactor = UiFormFactor.NECKBAND,
                            accentHex = "#EB0028",
                        ),
                    ),
                )
                DriverFamily.SOUNDCORE,
                DriverFamily.SONY_TANDEM,
                DriverFamily.BOSE_BMAP,
                DriverFamily.SAMSUNG_BUDS,
                DriverFamily.SENNHEISER_GAIA,
                DriverFamily.JBL_HAA,
                DriverFamily.APPLE_AAP,
                DriverFamily.BLUETRUM_ABMATE,
                -> DemoDriver(
                    EarbudState(
                        connected = true,
                        deviceName = "${family.name} Demo",
                        brand = family.name,
                        modelName = "${family.name} Preview",
                        protocolName = "Virtual Demo (${family.name})",
                        capabilities = DeviceCapabilities(
                            hasAnc = true,
                            hasTransparency = true,
                            hasHardwareEq = true,
                            hasFindMyBuds = true,
                        ),
                    ),
                )
                DriverFamily.BOAT_BES -> forCatalogModel(
                    catalog.findModel("Airdopes Supreme") ?: ModelSpec(
                        id = "airdopes_supreme",
                        brand = "boAt",
                        modelName = "Airdopes Supreme",
                        features = listOf("in_ear_detection", "spatial_audio", "touch_customization", "find_my_buds"),
                    ),
                )
                DriverFamily.CHIPSET_PROBE -> DemoDriver(
                    EarbudState(
                        connected = true,
                        deviceName = "JieLi / Probe Headset",
                        brand = "Chipset Probe",
                        modelName = "Universal + Chipset Probe",
                        protocolName = "Universal + Chipset Probe (Demo)",
                        battery = BatteryStatus(single = BatteryUnit(82)),
                        capabilities = DeviceCapabilities(hasFindMyBuds = true),
                    ),
                )
                DriverFamily.UNIVERSAL_ONLY -> DemoDriver(
                    EarbudState(
                        connected = true,
                        deviceName = "Universal Headset",
                        brand = "Universal Bluetooth",
                        modelName = "Standard A2DP/HFP",
                        protocolName = "Android Standard (Demo)",
                        battery = BatteryStatus(single = BatteryUnit(78)),
                        capabilities = DeviceCapabilities(hasFindMyBuds = true),
                    ),
                )
            }
        }
    }
}
