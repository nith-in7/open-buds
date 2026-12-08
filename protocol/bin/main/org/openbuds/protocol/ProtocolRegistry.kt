// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.openbuds.protocol.apple.AppleAapCommands
import org.openbuds.protocol.apple.AppleAapDriver
import org.openbuds.protocol.bluetrum.AbMateCommands
import org.openbuds.protocol.bluetrum.BluetrumAbMateDriver
import org.openbuds.protocol.boat.BoatBesDriver
import org.openbuds.protocol.bose.BoseBmapDriver
import org.openbuds.protocol.catalog.ModelSpec
import org.openbuds.protocol.jabra.JabraGaiaDriver
import org.openbuds.protocol.jabra.JabraGnpDriver
import org.openbuds.protocol.jbl.JblCommands
import org.openbuds.protocol.jbl.JblDriver
import org.openbuds.protocol.jieli.JieliRcspDriver
import org.openbuds.protocol.nothing.NothingDriver
import org.openbuds.protocol.oneplus.OnePlusDriver
import org.openbuds.protocol.samsung.SamsungBudsDriver
import org.openbuds.protocol.sennheiser.SennheiserGaiaDriver
import org.openbuds.protocol.sony.SonyTandemDriver
import org.openbuds.protocol.soundcore.SoundcoreDriver

/**
 * Self-contained plugin contract for each supported chipset/vendor protocol.
 * Adding a new earbud brand requires implementing this interface and adding one
 * entry to [ProtocolRegistry] — no UI or connection-loop edits needed.
 */
interface ProtocolDriverFactory {
    val protocolId: String
    val displayBrand: String
    val family: DriverFamily

    /** Confidence score >= 0 (0 = no match, higher = stronger fingerprint/catalog match). */
    fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int

    fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec

    fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver
}

object ProtocolRegistry {
    val factories: List<ProtocolDriverFactory> = listOf(
        NothingProtocolFactory,
        JabraGaiaProtocolFactory,
        JabraGnpProtocolFactory,
        OnePlusOpoProtocolFactory,
        SoundcoreProtocolFactory,
        SonyTandemProtocolFactory,
        BoseBmapProtocolFactory,
        SamsungBudsProtocolFactory,
        SennheiserGaiaProtocolFactory,
        JblHaaProtocolFactory,
        AppleAapProtocolFactory,
        BluetrumAbMateProtocolFactory,
        BoatBesProtocolFactory,
        JieliRcspProtocolFactory,
    )

    fun resolve(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): ProtocolDriverFactory? =
        factories
            .map { it to it.matchScore(fingerprint, catalogMatch) }
            .filter { (_, score) -> score > 0 }
            .maxByOrNull { (_, score) -> score }
            ?.first

    fun byFamily(family: DriverFamily): ProtocolDriverFactory? =
        factories.firstOrNull { it.family == family }

    fun byProtocolId(protocolId: String): ProtocolDriverFactory? =
        factories.firstOrNull { it.protocolId.equals(protocolId, ignoreCase = true) }
}

private object NothingProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "nothing_spp"
    override val displayBrand: String = "Nothing / CMF"
    override val family: DriverFamily = DriverFamily.NOTHING_CMF

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        return when {
            DeviceIdentifier.NOTHING_RFCOMM_UUID in fingerprint.allUuidsLower -> 100
            catalogMatch?.driverFamily == DriverFamily.NOTHING_CMF -> 90
            !norm.contains("watch") && (
                norm.startsWith("cmf ") || norm.startsWith("nothing ear") ||
                    norm == "ear (1)" || norm == "ear (2)" || norm == "ear (a)" || norm.startsWith("ear (")
                ) -> 80
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(uuids = listOf(DeviceIdentifier.NOTHING_RFCOMM_UUID), fallbackChannel = 15)

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        NothingDriver(deviceName, catalogMatch)
}

private object JabraGaiaProtocolFactory : ProtocolDriverFactory {
    private val GAIA_NAMES = listOf("jabra elite 2", "jabra elite 3", "jabra elite 4", "jabra elite 5", "jabra connect 5t")
    override val protocolId: String = "jabra_gaia"
    override val displayBrand: String = "Jabra (GAIA)"
    override val family: DriverFamily = DriverFamily.JABRA_GAIA

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        val uuids = fingerprint.allUuidsLower
        val isJabra = norm.contains("jabra") || DeviceIdentifier.isJabraOui(fingerprint.address)
        if (!isJabra) return 0
        return when {
            catalogMatch?.driverFamily == DriverFamily.JABRA_GAIA -> 95
            GAIA_NAMES.any { norm.contains(it) } -> 90
            DeviceIdentifier.GAIA_UUID in uuids && DeviceIdentifier.SPP_UUID !in uuids -> 85
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(uuids = listOf(DeviceIdentifier.GAIA_UUID, DeviceIdentifier.SPP_UUID), fallbackChannel = null)

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        JabraGaiaDriver(deviceName, catalogMatch)
}

private object JabraGnpProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "jabra_gnp"
    override val displayBrand: String = "Jabra (GNP)"
    override val family: DriverFamily = DriverFamily.JABRA_GNP

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        if (catalogMatch?.driverFamily == DriverFamily.JABRA_GAIA) return 0
        val norm = fingerprint.name.trim().lowercase()
        val isJabra = norm.contains("jabra") || DeviceIdentifier.isJabraOui(fingerprint.address)
        return when {
            catalogMatch?.driverFamily == DriverFamily.JABRA_GNP -> 98
            isJabra -> 94
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(uuids = listOf(DeviceIdentifier.SPP_UUID), fallbackChannel = 3)

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        JabraGnpDriver(deviceName, catalogMatch)
}

private object OnePlusOpoProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "oneplus_opo"
    override val displayBrand: String = "OnePlus / HeyMelody"
    override val family: DriverFamily = DriverFamily.ONEPLUS_OPO

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val uuids = fingerprint.allUuidsLower
        val isOnePlus = DeviceIdentifier.isOnePlusName(fingerprint.name)
        return when {
            DeviceIdentifier.OPO_SPP_UUID_FALLBACK in uuids -> 100
            isOnePlus && DeviceIdentifier.OPO_SPP_UUID_PRIMARY in uuids -> 98
            catalogMatch?.driverFamily == DriverFamily.ONEPLUS_OPO -> 92
            isOnePlus -> 85
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(
            uuids = listOf(
                DeviceIdentifier.OPO_SPP_UUID_PRIMARY,
                DeviceIdentifier.OPO_SPP_UUID_FALLBACK,
                DeviceIdentifier.SPP_UUID,
            ),
            fallbackChannel = 15,
        )

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        OnePlusDriver(deviceName, catalogMatch)
}

private object SoundcoreProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "soundcore_rfcomm"
    override val displayBrand: String = "Anker Soundcore"
    override val family: DriverFamily = DriverFamily.SOUNDCORE

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        val uuids = fingerprint.allUuidsLower
        return when {
            DeviceIdentifier.SOUNDCORE_UUID_PRIMARY in uuids || DeviceIdentifier.SOUNDCORE_UUID_ALT in uuids -> 98
            catalogMatch?.driverFamily == DriverFamily.SOUNDCORE -> 92
            norm.contains("soundcore") || norm.startsWith("liberty ") || norm.startsWith("space ") -> 82
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(
            uuids = listOf(
                DeviceIdentifier.SOUNDCORE_UUID_PRIMARY,
                DeviceIdentifier.SOUNDCORE_UUID_ALT,
                DeviceIdentifier.SPP_UUID,
            ),
            fallbackChannel = 1,
        )

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        SoundcoreDriver(deviceName, catalogMatch)
}

private object SonyTandemProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "sony_tandem"
    override val displayBrand: String = "Sony (Tandem)"
    override val family: DriverFamily = DriverFamily.SONY_TANDEM

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        val uuids = fingerprint.allUuidsLower
        return when {
            DeviceIdentifier.SONY_TANDEM_V2_UUID in uuids || DeviceIdentifier.SONY_TANDEM_V1_UUID in uuids -> 100
            catalogMatch?.driverFamily == DriverFamily.SONY_TANDEM -> 92
            norm.startsWith("wh-") || norm.startsWith("wf-") || norm.contains("linkbuds") || norm.contains("sony") -> 84
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(
            uuids = listOf(DeviceIdentifier.SONY_TANDEM_V2_UUID, DeviceIdentifier.SONY_TANDEM_V1_UUID),
            fallbackChannel = null,
        )

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        SonyTandemDriver(deviceName, catalogMatch)
}

private object BoseBmapProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "bose_bmap"
    override val displayBrand: String = "Bose (BMAP)"
    override val family: DriverFamily = DriverFamily.BOSE_BMAP

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        return when {
            catalogMatch?.driverFamily == DriverFamily.BOSE_BMAP -> 92
            norm.contains("bose") || norm.startsWith("qc") && norm.contains("ultra") -> 84
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(uuids = listOf(DeviceIdentifier.SPP_UUID), fallbackChannel = 8)

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        BoseBmapDriver(deviceName, catalogMatch)
}

private object SamsungBudsProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "samsung_buds"
    override val displayBrand: String = "Samsung Galaxy Buds"
    override val family: DriverFamily = DriverFamily.SAMSUNG_BUDS

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        val uuids = fingerprint.allUuidsLower
        if (norm.contains("watch")) return 0
        return when {
            DeviceIdentifier.SAMSUNG_BUDS_UUID in uuids || DeviceIdentifier.SAMSUNG_BUDS_ALT_UUID in uuids -> 100
            catalogMatch?.driverFamily == DriverFamily.SAMSUNG_BUDS -> 92
            norm.contains("galaxy buds") -> 86
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(
            uuids = listOf(
                DeviceIdentifier.SAMSUNG_BUDS_UUID,
                DeviceIdentifier.SAMSUNG_BUDS_ALT_UUID,
                DeviceIdentifier.SPP_UUID,
            ),
            fallbackChannel = null,
        )

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        SamsungBudsDriver(deviceName, catalogMatch)
}

private object SennheiserGaiaProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "sennheiser_gaia"
    override val displayBrand: String = "Sennheiser (GAIA)"
    override val family: DriverFamily = DriverFamily.SENNHEISER_GAIA

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        return when {
            catalogMatch?.driverFamily == DriverFamily.SENNHEISER_GAIA -> 94
            norm.contains("sennheiser") || norm.contains("momentum") || norm.contains("accentum") -> 85
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(uuids = listOf(DeviceIdentifier.GAIA_UUID, DeviceIdentifier.SPP_UUID), fallbackChannel = null)

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        SennheiserGaiaDriver(deviceName, catalogMatch)
}

private object JblHaaProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "jbl_haa"
    override val displayBrand: String = "JBL (Harman-AA)"
    override val family: DriverFamily = DriverFamily.JBL_HAA

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        val uuids = fingerprint.allUuidsLower
        return when {
            DeviceIdentifier.JBL_GATT_SERVICE_UUID in uuids -> 98
            catalogMatch?.driverFamily == DriverFamily.JBL_HAA -> 92
            norm.startsWith("jbl ") -> 84
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.BleGatt(
            serviceUuid = JblCommands.SERVICE_UUID,
            writeCharUuid = JblCommands.WRITE_CHAR_UUID,
            notifyCharUuid = JblCommands.NOTIFY_CHAR_UUID,
        )

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        JblDriver(deviceName, catalogMatch)
}

private object AppleAapProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "apple_aap"
    override val displayBrand: String = "Apple AirPods / Beats"
    override val family: DriverFamily = DriverFamily.APPLE_AAP

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val norm = fingerprint.name.trim().lowercase()
        val uuids = fingerprint.allUuidsLower
        return when {
            DeviceIdentifier.APPLE_AAP_UUID in uuids -> 100
            catalogMatch?.driverFamily == DriverFamily.APPLE_AAP -> 92
            norm.contains("airpods") || norm.contains("powerbeats") || norm.startsWith("beats ") -> 86
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(uuids = listOf(AppleAapCommands.SERVICE_UUID), fallbackChannel = null)

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        AppleAapDriver(deviceName, catalogMatch)
}

private object BluetrumAbMateProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "bluetrum_abmate"
    override val displayBrand: String = "Noise / Bluetrum AB-Mate"
    override val family: DriverFamily = DriverFamily.BLUETRUM_ABMATE

    private fun hasFdb3Service(uuids: Set<String>): Boolean =
        uuids.any { it.startsWith(DeviceIdentifier.BLUETRUM_GATT_PREFIX) }

    private fun hasFf01Service(uuids: Set<String>): Boolean =
        uuids.any { it.startsWith(DeviceIdentifier.BLUETRUM_FF01_PREFIX) }

    private fun hasBleService(uuids: Set<String>): Boolean =
        hasFdb3Service(uuids) || hasFf01Service(uuids)

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val uuids = fingerprint.allUuidsLower
        val isNoise = DeviceIdentifier.isNoiseOrBluetrumName(fingerprint.name)
        val isKnownOtherVendor = (catalogMatch != null && catalogMatch.driverFamily != DriverFamily.BLUETRUM_ABMATE) ||
            DeviceIdentifier.isJabraOui(fingerprint.address)
        return when {
            isKnownOtherVendor && !isNoise -> 0
            hasFdb3Service(uuids) -> 96
            hasFf01Service(uuids) && (isNoise || catalogMatch?.driverFamily == DriverFamily.BLUETRUM_ABMATE) -> 96
            catalogMatch?.driverFamily == DriverFamily.BLUETRUM_ABMATE -> 92
            isNoise -> 86
            // 0xFF01 also appears on non-Bluetrum chipsets (e.g. Airoha/Jabra); never outrank vendor/OUI matches.
            hasFf01Service(uuids) -> 50
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec {
        val uuids = fingerprint.allUuidsLower
        return if (hasBleService(uuids)) {
            val isFdb3 = uuids.any { it.startsWith(DeviceIdentifier.BLUETRUM_GATT_PREFIX) }
            val svc = if (isFdb3) AbMateCommands.SERVICE_FDB3 else AbMateCommands.SERVICE_FF01
            val writeChar = if (isFdb3) AbMateCommands.WRITE_FDB3 else AbMateCommands.WRITE_FF16
            TransportSpec.BleGatt(
                serviceUuid = svc,
                writeCharUuid = writeChar,
                notifyCharUuid = AbMateCommands.NOTIFY_FF18,
            )
        } else {
            TransportSpec.Rfcomm(uuids = listOf(DeviceIdentifier.SPP_UUID), fallbackChannel = 1)
        }
    }

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        BluetrumAbMateDriver(deviceName, catalogMatch, useSppCrc = true)
}

private object BoatBesProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "bes_tota_v2"
    override val displayBrand: String = "boAt (BES TOTA)"
    override val family: DriverFamily = DriverFamily.BOAT_BES

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val uuids = fingerprint.allUuidsLower
        val hasBesUuid = DeviceIdentifier.BES_OTA_UUID in uuids
        val isBoatName = DeviceIdentifier.isBoatName(fingerprint.name)
        return when {
            hasBesUuid && isBoatName -> 100
            catalogMatch?.driverFamily == DriverFamily.BOAT_BES -> 95
            hasBesUuid -> 70
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.Rfcomm(uuids = listOf(DeviceIdentifier.BES_OTA_UUID), fallbackChannel = null, preferInsecure = true)

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        BoatBesDriver(deviceName, modelSpec = catalogMatch)
}

private object JieliRcspProtocolFactory : ProtocolDriverFactory {
    override val protocolId: String = "jieli_rcsp"
    override val displayBrand: String = "JieLi RCSP (BLE)"
    override val family: DriverFamily = DriverFamily.CHIPSET_PROBE

    override fun matchScore(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): Int {
        val hasJieliUuid = fingerprint.allUuidsLower.any { it.startsWith(DeviceIdentifier.JIELI_GATT_PREFIX) }
        return when {
            hasJieliUuid -> 92
            catalogMatch?.protocolId.equals(protocolId, ignoreCase = true) -> 60
            else -> 0
        }
    }

    override fun transportSpec(fingerprint: DeviceFingerprint, catalogMatch: ModelSpec?): TransportSpec =
        TransportSpec.BleGatt(
            serviceUuid = JieliRcspDriver.SERVICE_UUID,
            writeCharUuid = JieliRcspDriver.WRITE_CHAR_UUID,
            notifyCharUuid = JieliRcspDriver.NOTIFY_CHAR_UUID,
        )

    override fun createDriver(deviceName: String, catalogMatch: ModelSpec?): EarbudDriver =
        JieliRcspDriver(deviceName, catalogMatch)
}
