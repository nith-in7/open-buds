// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.catalog

import org.openbuds.protocol.AncSubMode
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.TouchAction
import org.openbuds.protocol.TouchGesture
import org.openbuds.protocol.UiFormFactor

/** UI visual/layout metadata carried in catalog JSON so animations & themes adapt per model. */
data class ModelUiSpec(
    val formFactor: UiFormFactor = UiFormFactor.TWS_STEM_CASE,
    val accentHex: String? = null,
    val heroMotion: String = "tws_orbit",
) {
    fun toJsonValue(): JsonValue.Obj = JsonValue.Obj(
        linkedMapOf<String, JsonValue>(
            "formFactor" to JsonValue.Str(formFactor.name),
            "heroMotion" to JsonValue.Str(heroMotion),
        ).apply {
            if (!accentHex.isNullOrBlank()) put("accentColor", JsonValue.Str(accentHex))
        },
    )
}

/**
 * Brand-agnostic hardware metadata, protocol binding, quirks, and UI hints for any supported headset.
 * Parses v2 OpenBuds JSON (`models`), v1 `boat_catalog.json`, or vendor `data` envelopes seamlessly.
 */
data class ModelSpec(
    val id: String,
    val brand: String = "boAt",
    val modelName: String,
    val aliases: List<String> = emptyList(),
    val series: String = brand,
    val chipset: String = "BES TOTA v2",
    val protocolId: String = "bes_tota_v2",
    val driverFamily: DriverFamily = DriverFamily.BOAT_BES,
    val ancOffByte: Int = 0x04,
    val features: List<String> = emptyList(),
    val ancSubModes: List<AncSubMode> = emptyList(),
    val singleUnitBattery: Boolean = false,
    val sdpUuids: List<String> = emptyList(),
    val ui: ModelUiSpec = ModelUiSpec(),
) {
    fun hasFeature(slug: String): Boolean {
        val canonical = DeviceCatalogParser.normalizeFeatureSlug(slug)
        return features.any {
            it.equals(slug, ignoreCase = true) ||
                DeviceCatalogParser.normalizeFeatureSlug(it) == canonical
        }
    }

    /** Converts normalized catalog feature slugs into unified OpenBuds [DeviceCapabilities]. */
    fun toCapabilities(
        supportedGestures: List<TouchGesture> = DEFAULT_GESTURES,
        supportedActions: List<TouchAction> = DEFAULT_ACTIONS,
    ): DeviceCapabilities {
        val anc = hasFeature("anc")
        val ambient = hasFeature("ambient") || hasFeature("transparency")
        val ancLevels = hasFeature("anc_levels")
        val resolvedSubModes = when {
            ancSubModes.isNotEmpty() -> ancSubModes
            anc && ancLevels -> listOf(AncSubMode.HIGH, AncSubMode.MID, AncSubMode.LOW)
            else -> emptyList()
        }
        val eq = hasFeature("equalizer") || hasFeature("bes_eq")
        val customEq = hasFeature("custom_eq") || eq
        return DeviceCapabilities(
            hasAnc = anc,
            hasTransparency = ambient,
            supportedAncSubModes = resolvedSubModes,
            hasLowLatency = hasFeature("beast_mode") || hasFeature("low_latency"),
            hasWearDetection = hasFeature("in_ear_detection") || hasFeature("wear_detection"),
            hasSpatialAudio = hasFeature("spatial_audio") || hasFeature("dolby_audio"),
            hasSpatialHeadTracking = hasFeature("spatial_head_tracking"),
            hasTouchCustomization = hasFeature("touch_customization"),
            supportedTouchGestures = if (hasFeature("touch_customization")) supportedGestures else emptyList(),
            supportedTouchActions = if (hasFeature("touch_customization")) supportedActions else emptyList(),
            hasHardwareEq = eq,
            hasCustomHardwareEq = customEq,
            hasFindMyBuds = hasFeature("find_my_buds"),
        )
    }

    fun toJsonValue(): JsonValue.Obj = JsonValue.Obj(
        linkedMapOf(
            "id" to JsonValue.Str(id),
            "brand" to JsonValue.Str(brand),
            "modelName" to JsonValue.Str(modelName),
            "aliases" to JsonValue.Arr(aliases.map { JsonValue.Str(it) }),
            "series" to JsonValue.Str(series),
            "chipset" to JsonValue.Str(chipset),
            "protocolId" to JsonValue.Str(protocolId),
            "driverFamily" to JsonValue.Str(driverFamily.name),
            "ancOffByte" to JsonValue.Num(ancOffByte.toDouble()),
            "singleUnitBattery" to JsonValue.Bool(singleUnitBattery),
            "features" to JsonValue.Arr(features.map { JsonValue.Str(it) }),
            "ancSubModes" to JsonValue.Arr(ancSubModes.map { JsonValue.Str(it.name) }),
            "sdpUuids" to JsonValue.Arr(sdpUuids.map { JsonValue.Str(it) }),
            "ui" to ui.toJsonValue(),
        ),
    )

    companion object {
        val DEFAULT_GESTURES = listOf(
            TouchGesture.SINGLE_LEFT,
            TouchGesture.SINGLE_RIGHT,
            TouchGesture.DOUBLE_LEFT,
            TouchGesture.DOUBLE_RIGHT,
            TouchGesture.TRIPLE_LEFT,
            TouchGesture.TRIPLE_RIGHT,
            TouchGesture.LONG_PRESS_LEFT,
            TouchGesture.LONG_PRESS_RIGHT,
        )

        val DEFAULT_ACTIONS = listOf(
            TouchAction.NONE,
            TouchAction.PLAY_PAUSE,
            TouchAction.PREV_TRACK,
            TouchAction.NEXT_TRACK,
            TouchAction.VOICE_ASSISTANT,
            TouchAction.VOLUME_UP,
            TouchAction.VOLUME_DOWN,
            TouchAction.NOISE_CONTROL,
            TouchAction.LOW_LATENCY,
            TouchAction.SPATIAL_AUDIO,
            TouchAction.CALLBACK,
        )
    }
}

/** Multi-brand searchable device feature catalog backed by server-syncable JSON. */
data class DeviceCatalog(
    val schemaVersion: Int = 2,
    val updatedAt: String = "",
    val source: String = "bundled",
    val models: List<ModelSpec> = emptyList(),
) {
    val brands: List<String> get() = models.map { it.brand }.distinct()

    /**
     * Resolves a Bluetooth device name against [models] by exact match, alias match,
     * or longest normalized substring match.
     */
    fun findModel(btName: String): ModelSpec? {
        val norm = normalizeName(btName)
        if (norm.isEmpty()) return null

        models.firstOrNull { normalizeName(it.modelName) == norm }?.let { return it }
        models.firstOrNull { spec ->
            spec.aliases.any { normalizeName(it) == norm }
        }?.let { return it }

        val paddedNorm = " $norm "
        return models
            .flatMap { spec ->
                (listOf(spec.modelName) + spec.aliases).map { normalizeName(it) to spec }
            }
            .filter { (candidate, _) ->
                candidate.length >= 4 && paddedNorm.contains(" $candidate ")
            }
            .maxByOrNull { (candidate, _) -> candidate.length }
            ?.second
    }

    fun toJsonString(pretty: Boolean = true): String = JsonLite.format(
        JsonValue.Obj(
            linkedMapOf(
                "schemaVersion" to JsonValue.Num(schemaVersion.toDouble()),
                "updatedAt" to JsonValue.Str(updatedAt),
                "source" to JsonValue.Str(source),
                "brands" to JsonValue.Arr(brands.map { JsonValue.Str(it) }),
                "models" to JsonValue.Arr(models.map { it.toJsonValue() }),
            ),
        ),
        pretty = pretty,
    )

    companion object {
        private fun normalizeName(raw: String): String =
            raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}

object DeviceCatalogParser {
    private val FALLBACK_SUPREME = ModelSpec(
        id = "airdopes_supreme",
        brand = "boAt",
        modelName = "Airdopes Supreme",
        aliases = listOf("Airdopes Prime Supreme"),
        series = "Airdopes",
        chipset = "BES TOTA v2",
        protocolId = "bes_tota_v2",
        driverFamily = DriverFamily.BOAT_BES,
        ancOffByte = 0x04,
        features = listOf("in_ear_detection", "spatial_audio", "touch_customization", "find_my_buds"),
        ui = ModelUiSpec(UiFormFactor.TWS_STEM_CASE, "#FF2D20", "tws_orbit"),
    )

    fun loadBundled(): DeviceCatalog {
        val stream = DeviceCatalogParser::class.java.getResourceAsStream("/device_catalog.json")
            ?: DeviceCatalogParser::class.java.getResourceAsStream("/boat_catalog.json")
            ?: return DeviceCatalog(
                schemaVersion = 2,
                updatedAt = "fallback",
                source = "bundled",
                models = listOf(FALLBACK_SUPREME),
            )
        return stream.bufferedReader().use { parse(it.readText(), sourceOverride = "bundled") }
    }

    /**
     * Parses OpenBuds v2 catalog JSON (`models`), v1 boAt JSON (`models`), or vendor-shaped
     * hearable metadata JSON (`{ "data": [...] }` with `hearableName` / `featureList`).
     */
    fun parse(jsonText: String, sourceOverride: String? = null): DeviceCatalog {
        val root = JsonLite.parse(jsonText) as? JsonValue.Obj
            ?: error("Catalog root must be a JSON object")

        val schemaVersion = root.intOrNull("schemaVersion") ?: 2
        val updatedAt = root.stringOrNull("updatedAt") ?: ""
        val source = sourceOverride ?: root.stringOrNull("source") ?: "server"

        val items = root.arrayOrNull("models")?.items
            ?: root.arrayOrNull("data")?.items
            ?: error("Catalog JSON missing 'models' or 'data' array")

        val specs = items.mapNotNull { entry ->
            (entry as? JsonValue.Obj)?.let(::parseModelEntry)
        }
        return DeviceCatalog(
            schemaVersion = schemaVersion,
            updatedAt = updatedAt,
            source = source,
            models = specs,
        )
    }

    private fun parseModelEntry(obj: JsonValue.Obj): ModelSpec? {
        val modelName = obj.stringOrNull("modelName")
            ?: obj.stringOrNull("hearableName")
            ?: return null

        val id = obj.stringOrNull("id")
            ?: modelName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

        val matchers = obj.objOrNull("matchers")
        val aliases = buildList {
            obj.arrayOrNull("aliases")?.items?.forEach { v ->
                (v as? JsonValue.Str)?.value?.takeIf { it.isNotBlank() }?.let(::add)
            }
            matchers?.arrayOrNull("btNames")?.items?.forEach { v ->
                (v as? JsonValue.Str)?.value?.takeIf { it.isNotBlank() && it != modelName }?.let(::add)
            }
            obj.stringOrNull("hearableBleName")?.takeIf { it.isNotBlank() && it != modelName }?.let(::add)
        }.distinct()

        val sdpUuids = (obj.arrayOrNull("sdpUuids")?.items
            ?: matchers?.arrayOrNull("sdpUuids")?.items)
            ?.mapNotNull { (it as? JsonValue.Str)?.value }
            .orEmpty()

        val chipset = obj.stringOrNull("chipset")
            ?: obj.stringOrNull("sdk_type")
            ?: "BES TOTA v2"

        val rawProto = obj.stringOrNull("protocolId")
        val driverFamily = parseDriverFamily(obj.stringOrNull("driverFamily"), rawProto, chipset)
        val protocolId = rawProto ?: familyToProtocolId(driverFamily)

        val brand = obj.stringOrNull("brand") ?: inferBrand(modelName, driverFamily)
        val series = obj.stringOrNull("series") ?: inferSeries(modelName, brand)

        val rawFeatures = (obj.arrayOrNull("features")?.items
            ?: obj.arrayOrNull("featureList")?.items
            ?: emptyList())
            .mapNotNull { (it as? JsonValue.Str)?.value?.let(::normalizeFeatureSlug) }
            .distinct()

        val ancSubModes = (obj.arrayOrNull("ancSubModes")?.items ?: emptyList())
            .mapNotNull { item ->
                val raw = (item as? JsonValue.Str)?.value?.uppercase() ?: return@mapNotNull null
                AncSubMode.entries.firstOrNull { it.name == raw }
            }

        val quirks = obj.objOrNull("quirks")
        val ancOffByte = quirks?.intOrNull("ancOffByte")
            ?: obj.intOrNull("ancOffByte")
            ?: if (
                modelName.equals("Nirvana Zenith", ignoreCase = true) ||
                modelName.equals("Nirvana Nebula", ignoreCase = true)
            ) 0x03 else 0x04

        val singleUnit = obj.boolOrNull("singleUnitBattery")
            ?: quirks?.boolOrNull("singleUnitBattery")
            ?: series.equals("Rockerz", ignoreCase = true)

        val uiObj = obj.objOrNull("ui")
        val formFactor = uiObj?.stringOrNull("formFactor")
            ?.let { raw -> UiFormFactor.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } }
            ?: inferFormFactor(modelName, series, singleUnit)

        val accentHex = uiObj?.stringOrNull("accentColor") ?: uiObj?.stringOrNull("accentHex")
        val heroMotion = uiObj?.stringOrNull("heroMotion") ?: when (formFactor) {
            UiFormFactor.NECKBAND -> "neckband_pulse"
            UiFormFactor.OVER_EAR -> "overear_rings"
            UiFormFactor.OPEN_EAR -> "clip_wave"
            else -> "tws_orbit"
        }

        return ModelSpec(
            id = id,
            brand = brand,
            modelName = modelName,
            aliases = aliases,
            series = series,
            chipset = chipset,
            protocolId = protocolId,
            driverFamily = driverFamily,
            ancOffByte = ancOffByte,
            features = rawFeatures,
            ancSubModes = ancSubModes,
            singleUnitBattery = singleUnit,
            sdpUuids = sdpUuids,
            ui = ModelUiSpec(formFactor = formFactor, accentHex = accentHex, heroMotion = heroMotion),
        )
    }

    private fun parseDriverFamily(rawFamily: String?, rawProto: String?, chipset: String): DriverFamily {
        if (!rawFamily.isNullOrBlank()) {
            if (rawFamily.equals("BOAT_PROBE", ignoreCase = true)) return DriverFamily.CHIPSET_PROBE
            DriverFamily.entries.firstOrNull { it.name.equals(rawFamily, ignoreCase = true) }?.let { return it }
        }
        if (!rawProto.isNullOrBlank()) {
            return when (rawProto.lowercase()) {
                "bes_tota_v2", "bes" -> DriverFamily.BOAT_BES
                "nothing_spp", "nothing" -> DriverFamily.NOTHING_CMF
                "jabra_gnp" -> DriverFamily.JABRA_GNP
                "jabra_gaia" -> DriverFamily.JABRA_GAIA
                "oneplus_opo", "opo_v1", "heymelody" -> DriverFamily.ONEPLUS_OPO
                "soundcore_rfcomm", "soundcore" -> DriverFamily.SOUNDCORE
                "sony_tandem", "sony" -> DriverFamily.SONY_TANDEM
                "bose_bmap", "bose" -> DriverFamily.BOSE_BMAP
                "samsung_buds", "samsung" -> DriverFamily.SAMSUNG_BUDS
                "sennheiser_gaia", "sennheiser" -> DriverFamily.SENNHEISER_GAIA
                "jbl_haa", "jbl" -> DriverFamily.JBL_HAA
                "apple_aap", "apple", "airpods" -> DriverFamily.APPLE_AAP
                "bluetrum_abmate", "abmate", "bluetrum", "noise" -> DriverFamily.BLUETRUM_ABMATE
                "jieli_rcsp" -> DriverFamily.CHIPSET_PROBE
                else -> DriverFamily.CHIPSET_PROBE
            }
        }
        return if (chipset.contains("bes", ignoreCase = true)) DriverFamily.BOAT_BES else DriverFamily.CHIPSET_PROBE
    }

    private fun familyToProtocolId(family: DriverFamily): String = when (family) {
        DriverFamily.BOAT_BES -> "bes_tota_v2"
        DriverFamily.NOTHING_CMF -> "nothing_spp"
        DriverFamily.JABRA_GNP -> "jabra_gnp"
        DriverFamily.JABRA_GAIA -> "jabra_gaia"
        DriverFamily.ONEPLUS_OPO -> "oneplus_opo"
        DriverFamily.SOUNDCORE -> "soundcore_rfcomm"
        DriverFamily.SONY_TANDEM -> "sony_tandem"
        DriverFamily.BOSE_BMAP -> "bose_bmap"
        DriverFamily.SAMSUNG_BUDS -> "samsung_buds"
        DriverFamily.SENNHEISER_GAIA -> "sennheiser_gaia"
        DriverFamily.JBL_HAA -> "jbl_haa"
        DriverFamily.APPLE_AAP -> "apple_aap"
        DriverFamily.BLUETRUM_ABMATE -> "bluetrum_abmate"
        DriverFamily.CHIPSET_PROBE -> "jieli_or_probe"
        DriverFamily.UNIVERSAL_ONLY -> "universal"
    }

    private fun inferBrand(modelName: String, family: DriverFamily): String = when {
        family == DriverFamily.NOTHING_CMF && modelName.startsWith("CMF", ignoreCase = true) -> "CMF by Nothing"
        family == DriverFamily.NOTHING_CMF -> "Nothing"
        family == DriverFamily.JABRA_GNP || family == DriverFamily.JABRA_GAIA || modelName.contains("Jabra", true) -> "Jabra"
        else -> "boAt"
    }

    private fun inferSeries(modelName: String, brand: String): String = when {
        modelName.startsWith("Airdopes", ignoreCase = true) -> "Airdopes"
        modelName.startsWith("Nirvana", ignoreCase = true) -> "Nirvana"
        modelName.startsWith("Rockerz", ignoreCase = true) -> "Rockerz"
        else -> brand
    }

    private fun inferFormFactor(modelName: String, series: String, singleUnit: Boolean): UiFormFactor {
        val low = modelName.lowercase()
        return when {
            "clip" in low -> UiFormFactor.OPEN_EAR
            "650 pro" in low || "551" in low || "450" in low || "512 anc" in low -> UiFormFactor.OVER_EAR
            singleUnit || series.equals("Rockerz", ignoreCase = true) -> UiFormFactor.NECKBAND
            else -> UiFormFactor.TWS_STEM_CASE
        }
    }

    internal fun normalizeFeatureSlug(raw: String): String {
        val norm = raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_")
        return when {
            norm in setOf("anc", "active_noise_cancellation") -> "anc"
            norm in setOf("ambient", "transparency", "ambient_mode", "enx") -> "ambient"
            norm in setOf("anc_levels", "anc_intensity", "multi_mode_anc", "anc_new") -> "anc_levels"
            norm in setOf("spatial", "spatial_audio", "bes_spatial", "3d_audio") -> "spatial_audio"
            norm in setOf("dolby", "dolby_audio", "dolby_atoms") -> "dolby_audio"
            norm in setOf("in_ear", "in_ear_detection", "wear_detection", "smart_in_ear") -> "in_ear_detection"
            norm in setOf("beast", "beast_mode", "low_latency", "gaming_mode") -> "beast_mode"
            norm in setOf("eq", "equalizer", "bes_eq", "preset_eq") -> "equalizer"
            norm in setOf("custom_eq", "custom_equalizer") -> "custom_eq"
            norm in setOf("touch", "touch_controls", "touch_customization", "button_customization", "gesture_control") -> "touch_customization"
            norm in setOf("find_my_buds", "find_device", "find_my_device") -> "find_my_buds"
            norm in setOf("multipoint", "multipoint_connectivity", "dual_device") -> "multipoint"
            else -> norm
        }
    }
}
