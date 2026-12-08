// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

/** Physical placement of an individual earbud, distinct from charge percentage and electrical charging. */
enum class BudPlacement {
    UNKNOWN,
    IN_EAR,
    OUT_OF_EAR,
    IN_OPEN_CASE,
    IN_CLOSED_CASE,
    DISCONNECTED,
}

/** Battery charge, electrical charging flag, and physical placement for one earbud component. */
data class BatteryUnit(
    val percent: Int? = null,
    val charging: Boolean = false,
    val placement: BudPlacement = BudPlacement.UNKNOWN,
) {
    /** Explicit docked status when known (`true` = in case, `false` = out of case, `null` = unknown/offline). */
    val isInCase: Boolean?
        get() = when (placement) {
            BudPlacement.IN_OPEN_CASE, BudPlacement.IN_CLOSED_CASE -> true
            BudPlacement.IN_EAR, BudPlacement.OUT_OF_EAR -> false
            BudPlacement.UNKNOWN, BudPlacement.DISCONNECTED -> null
        }
}

/** Combined battery readout across TWS buds, charging case, or single-unit headphones. */
data class BatteryStatus(
    val left: BatteryUnit = BatteryUnit(),
    val right: BatteryUnit = BatteryUnit(),
    val case: BatteryUnit = BatteryUnit(),
    val single: BatteryUnit = BatteryUnit(),
)

/** Top-level noise cancellation state shared by all UI surfaces and automations. */
enum class NoiseMode {
    OFF,
    ANC,
    TRANSPARENCY,
}

/** Optional ANC intensity or sub-mode supported by CMF/Nothing and Jabra earbuds. */
enum class AncSubMode(val label: String) {
    HIGH("High"),
    MID("Mid"),
    LOW("Low"),
    ADAPTIVE("Adaptive"),
    COMFORTABLE("Comfort"),
}

data class EqPreset(
    val id: Int,
    val name: String,
    val gainsDb: List<Float> = emptyList(),
)

data class EqBand(
    val freqHz: Int,
    val gainDb: Float,
    val q: Float = 1.0f,
)

/** Configurable physical touch gestures exposed by supported earbuds. */
enum class TouchGesture(val label: String) {
    SINGLE_LEFT("Left · Single Tap"),
    SINGLE_RIGHT("Right · Single Tap"),
    DOUBLE_LEFT("Left · Double Tap"),
    DOUBLE_RIGHT("Right · Double Tap"),
    TRIPLE_LEFT("Left · Triple Tap"),
    TRIPLE_RIGHT("Right · Triple Tap"),
    LONG_PRESS_LEFT("Left · Long Press"),
    LONG_PRESS_RIGHT("Right · Long Press"),
}

/** High-level actions assignable to configurable earbud touch gestures. */
enum class TouchAction(val label: String) {
    NONE("Disabled"),
    PLAY_PAUSE("Play / Pause"),
    PLAY("Play"),
    PAUSE("Pause / Stop"),
    NEXT_TRACK("Next Track"),
    PREV_TRACK("Previous Track"),
    VOLUME_UP("Volume Up"),
    VOLUME_DOWN("Volume Down"),
    VOICE_ASSISTANT("Voice Assistant"),
    NOISE_CONTROL("Noise Control (ANC)"),
    SPEAK_THRU("Speak-Thru"),
    LOW_LATENCY("Beast / Game Mode"),
    SPATIAL_AUDIO("Spatial Audio"),
    CALLBACK("Call Back"),
}

/** Form factor hint driving hero illustrations and animations across brands. */
enum class UiFormFactor {
    TWS_STEM_CASE,
    TWS_COMPACT,
    NECKBAND,
    OVER_EAR,
    OPEN_EAR,
}

data class DeviceCapabilities(
    val hasAnc: Boolean = false,
    val hasTransparency: Boolean = false,
    val supportedAncSubModes: List<AncSubMode> = emptyList(),
    val maxAncLevel: Int = 0,
    val maxTransparencyLevel: Int = 0,
    val hasLowLatency: Boolean = false,
    val hasWearDetection: Boolean = false,
    val hasSpatialAudio: Boolean = false,
    val hasSpatialHeadTracking: Boolean = false,
    val hasTouchCustomization: Boolean = false,
    val supportedTouchGestures: List<TouchGesture> = emptyList(),
    val supportedTouchActions: List<TouchAction> = emptyList(),
    val hasHardwareEq: Boolean = false,
    val hasCustomHardwareEq: Boolean = false,
    val hasBassWave: Boolean = false,
    val hasDualConnection: Boolean = false,
    val hasFindMyBuds: Boolean = false,
)

/** Unified observable state rendered by the Compose UI, Quick Settings Tile, and Automations. */
data class EarbudState(
    val connected: Boolean = false,
    val deviceName: String = "",
    val brand: String = "Universal",
    val modelName: String = "",
    val firmware: String = "",
    val protocolName: String = "Android Standard",
    val battery: BatteryStatus = BatteryStatus(),
    val noiseMode: NoiseMode = NoiseMode.OFF,
    val ancSubMode: AncSubMode = AncSubMode.HIGH,
    val ancLevel: Int = 0,
    val transparencyLevel: Int = 0,
    val lowLatency: Boolean = false,
    val wearDetection: Boolean = false,
    val leftWorn: Boolean? = null,
    val rightWorn: Boolean? = null,
    val spatialAudio: Boolean = false,
    val spatialHeadTracking: Boolean = false,
    val bassWaveEnabled: Boolean = false,
    val bassWaveLevel: Int = 0,
    val dualConnection: Boolean = false,
    val touchMappings: Map<TouchGesture, TouchAction> = emptyMap(),
    val eqPresets: List<EqPreset> = emptyList(),
    val activeEqPresetId: Int? = null,
    val customEqBands: List<EqBand> = emptyList(),
    val formFactor: UiFormFactor = UiFormFactor.TWS_STEM_CASE,
    val accentHex: String? = null,
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val lastError: String? = null,
)
