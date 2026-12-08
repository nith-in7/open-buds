// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

/** Resolved driver family and recommended RFCOMM service UUIDs for a paired device. */
enum class DriverFamily {
    NOTHING_CMF,
    JABRA_GNP,
    JABRA_GAIA,
    ONEPLUS_OPO,
    SOUNDCORE,
    SONY_TANDEM,
    BOSE_BMAP,
    SAMSUNG_BUDS,
    SENNHEISER_GAIA,
    JBL_HAA,
    APPLE_AAP,
    BLUETRUM_ABMATE,
    BOAT_BES,
    CHIPSET_PROBE,
    UNIVERSAL_ONLY,
}

/** Known white-label earbud chipset families detectable from SDP or BLE GATT UUIDs. */
enum class ChipsetHint(val label: String) {
    JIELI_RCSP("JieLi RCSP (0xAE00)"),
    BLUETRUM_ABMATE("Bluetrum ABMate (0xFDB3)"),
    AIROHA_RACE("Airoha RACE"),
    BES_TOTA("BES / Bestechnic"),
    QUALCOMM_GAIA("Qualcomm GAIA"),
    GOOGLE_FAST_PAIR("Google Fast Pair"),
}

data class IdentifiedDevice(
    val family: DriverFamily,
    val displayBrand: String,
    val rfcommUuids: List<String>,
    val fallbackRfcommChannel: Int? = null,
    val hintModelName: String = "",
)

/**
 * Fingerprints bonded devices strictly by SDP service UUIDs and known device names
 * so unknown headsets never receive unverified vendor packets.
 */
object DeviceIdentifier {
    const val NOTHING_RFCOMM_UUID = "aeac4a03-dff5-498f-843a-34487cf133eb"
    const val SPP_UUID = "00001101-0000-1000-8000-00805f9b34fb"
    const val GAIA_UUID = "00001107-d102-11e1-9b23-00025b00a5a5"
    const val OPO_SPP_UUID_PRIMARY = "00001107-d102-11e1-9b23-00025b00a5a5"
    const val OPO_SPP_UUID_FALLBACK = "0000079a-d102-11e1-9b23-00025b00a5a5"
    const val SOUNDCORE_UUID_PRIMARY = "011cf5da-0000-1000-8000-00805f9b34fb"
    const val SOUNDCORE_UUID_ALT = "0cf12d31-fac3-4553-bd80-d6832e7b329b"
    const val SONY_TANDEM_V2_UUID = "956c7b26-d49a-4ba8-b03f-b17d393cb6e2"
    const val SONY_TANDEM_V1_UUID = "96cc203e-5068-46ad-b32d-e316f5e069ba"
    const val SAMSUNG_BUDS_UUID = "2e73a4ad-332d-41fc-90e2-16bef06523f2"
    const val SAMSUNG_BUDS_ALT_UUID = "a23d00bc-217c-123b-9c00-fc44577136ee"
    const val JBL_GATT_SERVICE_UUID = "65786365-6c70-6f69-6e74-2e636f6d0000"
    const val APPLE_AAP_UUID = "74ec2172-0bad-4d01-8f77-997b2be0722a"
    const val FAST_PAIR_UUID = "df21fe2c-2515-4fdb-8886-f12c4d67927c"
    const val AIROHA_SPP_UUID = "00000000-0000-0000-0099-aabbccddeeff"
    const val AIROHA_GATT_UUID = "5052494d-2dab-0341-6972-6f6861424c45"
    const val BES_OTA_UUID = "66666666-6666-6666-6666-666666666666"
    const val JIELI_GATT_PREFIX = "0000ae00-"
    const val BLUETRUM_GATT_PREFIX = "0000fdb3-"
    const val BLUETRUM_FF01_PREFIX = "0000ff01-"

    private val JABRA_GAIA_NAMES = listOf(
        "jabra elite 2",
        "jabra elite 3",
        "jabra elite 4",
        "jabra elite 5",
        "jabra connect 5t",
    )

    private val BOAT_KEYWORDS = listOf(
        "boat",
        "airdopes",
        "nirvana",
        "rockerz",
        "immortal",
    )

    // Verified IEEE OUIs registered to GN Audio A/S (Jabra) so renamed devices are still recognized.
    private val JABRA_OUIS = setOf(
        "50:c2:75",
        "70:bf:92",
        "74:5c:4b",
    )

    internal fun isJabraOui(address: String): Boolean =
        address.trim().lowercase().take(8) in JABRA_OUIS

    private val ONEPLUS_KEYWORDS = listOf(
        "oneplus",
        "bullets wireless",
        "nord buds",
        "oppo enco",
        "realme buds",
        "realme techlife",
        "dizo",
    )

    internal fun isOnePlusName(name: String): Boolean {
        val norm = name.trim().lowercase()
        return ONEPLUS_KEYWORDS.any { norm.contains(it) }
    }

    internal fun isNoiseOrBluetrumName(name: String): Boolean {
        val norm = name.trim().lowercase()
        return norm.contains("noise") || norm.contains("abmate") || norm.contains("bluetrum")
    }

    fun isBoatName(name: String): Boolean {
        val norm = name.trim().lowercase()
        return BOAT_KEYWORDS.any { norm.contains(it) }
    }

    fun identify(name: String, sdpUuids: List<String>, address: String = ""): IdentifiedDevice {
        val normalizedName = name.trim().lowercase()
        val uuids = sdpUuids.map { it.trim().lowercase() }.toSet()
        val oui = address.trim().lowercase().take(8)

        if (NOTHING_RFCOMM_UUID in uuids ||
            (!normalizedName.contains("watch") && (
                normalizedName.startsWith("cmf ") ||
                    normalizedName.startsWith("nothing ear") ||
                    normalizedName == "ear (1)" ||
                    normalizedName == "ear (2)" ||
                    normalizedName == "ear (a)" ||
                    normalizedName.startsWith("ear (")
                ))
        ) {
            return IdentifiedDevice(
                family = DriverFamily.NOTHING_CMF,
                displayBrand = if (normalizedName.startsWith("cmf")) "CMF by Nothing" else "Nothing",
                rfcommUuids = listOf(NOTHING_RFCOMM_UUID),
                fallbackRfcommChannel = 15,
                hintModelName = name,
            )
        }

        if (normalizedName.contains("jabra") || oui in JABRA_OUIS) {
            val isGaiaModel = JABRA_GAIA_NAMES.any { normalizedName.contains(it) } ||
                (GAIA_UUID in uuids && SPP_UUID !in uuids)
            return if (isGaiaModel) {
                IdentifiedDevice(
                    family = DriverFamily.JABRA_GAIA,
                    displayBrand = "Jabra",
                    rfcommUuids = listOf(GAIA_UUID, SPP_UUID),
                    fallbackRfcommChannel = null,
                    hintModelName = name,
                )
            } else {
                IdentifiedDevice(
                    family = DriverFamily.JABRA_GNP,
                    displayBrand = "Jabra",
                    rfcommUuids = listOf(SPP_UUID),
                    fallbackRfcommChannel = 3,
                    hintModelName = name,
                )
            }
        }

        if (OPO_SPP_UUID_FALLBACK in uuids || isOnePlusName(name)) {
            return IdentifiedDevice(
                family = DriverFamily.ONEPLUS_OPO,
                displayBrand = when {
                    normalizedName.contains("oppo") -> "OPPO"
                    normalizedName.contains("realme") -> "realme"
                    else -> "OnePlus"
                },
                rfcommUuids = listOf(OPO_SPP_UUID_PRIMARY, OPO_SPP_UUID_FALLBACK, SPP_UUID),
                fallbackRfcommChannel = 15,
                hintModelName = name,
            )
        }

        if (uuids.any { it.startsWith(BLUETRUM_GATT_PREFIX) } || isNoiseOrBluetrumName(name)) {
            return IdentifiedDevice(
                family = DriverFamily.BLUETRUM_ABMATE,
                displayBrand = if (normalizedName.contains("noise")) "Noise" else "Bluetrum AB-Mate",
                rfcommUuids = listOf(SPP_UUID),
                fallbackRfcommChannel = 1,
                hintModelName = name,
            )
        }

        if (BOAT_KEYWORDS.any { normalizedName.contains(it) }) {
            if (BES_OTA_UUID in uuids) {
                return IdentifiedDevice(
                    family = DriverFamily.BOAT_BES,
                    displayBrand = "boAt (BES TOTA)",
                    rfcommUuids = listOf(BES_OTA_UUID),
                    fallbackRfcommChannel = null,
                    hintModelName = name,
                )
            }
            return IdentifiedDevice(
                family = DriverFamily.CHIPSET_PROBE,
                displayBrand = "boAt (Probe + Universal)",
                rfcommUuids = emptyList(),
                fallbackRfcommChannel = null,
                hintModelName = name,
            )
        }

        return IdentifiedDevice(
            family = DriverFamily.UNIVERSAL_ONLY,
            displayBrand = "Universal Bluetooth",
            rfcommUuids = emptyList(),
            fallbackRfcommChannel = null,
            hintModelName = name,
        )
    }

    /** Detects likely underlying chipset/protocol stacks from SDP or BLE GATT UUID strings (read-only). */
    fun fingerprintUuids(uuids: List<String>): List<ChipsetHint> = buildList {
        val lower = uuids.map { it.trim().lowercase() }
        if (lower.any { it.startsWith(JIELI_GATT_PREFIX) }) add(ChipsetHint.JIELI_RCSP)
        if (lower.any { it.startsWith(BLUETRUM_GATT_PREFIX) }) add(ChipsetHint.BLUETRUM_ABMATE)
        if (lower.any { it == AIROHA_SPP_UUID || it == AIROHA_GATT_UUID }) add(ChipsetHint.AIROHA_RACE)
        if (lower.any { it == BES_OTA_UUID }) add(ChipsetHint.BES_TOTA)
        if (lower.any { it == GAIA_UUID }) add(ChipsetHint.QUALCOMM_GAIA)
        if (lower.any { it == FAST_PAIR_UUID }) add(ChipsetHint.GOOGLE_FAST_PAIR)
    }
}
