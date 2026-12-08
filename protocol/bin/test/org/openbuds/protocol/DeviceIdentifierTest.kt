// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DeviceIdentifierTest {
    @Test
    fun `identifies CMF Buds by name and Nothing UUID`() {
        val byUuid = DeviceIdentifier.identify("My Buds", listOf(DeviceIdentifier.NOTHING_RFCOMM_UUID))
        assertEquals(DriverFamily.NOTHING_CMF, byUuid.family)
        assertEquals(15, byUuid.fallbackRfcommChannel)

        val byName = DeviceIdentifier.identify("CMF Buds Pro 2", emptyList())
        assertEquals(DriverFamily.NOTHING_CMF, byName.family)
        assertEquals("CMF by Nothing", byName.displayBrand)
    }

    @Test
    fun `identifies Jabra GNP vs Jabra GAIA models`() {
        val gnp = DeviceIdentifier.identify("Jabra Elite 8 Active", listOf(DeviceIdentifier.SPP_UUID))
        assertEquals(DriverFamily.JABRA_GNP, gnp.family)

        val gaia = DeviceIdentifier.identify("Jabra Elite 4", listOf(DeviceIdentifier.GAIA_UUID))
        assertEquals(DriverFamily.JABRA_GAIA, gaia.family)

        val elite10 = DeviceIdentifier.identify("Jabra Elite 10", listOf(DeviceIdentifier.SPP_UUID))
        assertEquals(DriverFamily.JABRA_GNP, elite10.family)

        val renamedJabra = DeviceIdentifier.identify("SANDY", emptyList(), "50:C2:75:2B:93:3B")
        assertEquals(DriverFamily.JABRA_GNP, renamedJabra.family)
        assertEquals("Jabra", renamedJabra.displayBrand)
    }

    @Test
    fun `identifies boAt Airdopes BES vs Probe and fingerprints chipset UUIDs`() {
        val boatBes = DeviceIdentifier.identify(
            "Airdopes Supreme",
            listOf(DeviceIdentifier.BES_OTA_UUID, DeviceIdentifier.FAST_PAIR_UUID),
        )
        assertEquals(DriverFamily.BOAT_BES, boatBes.family)
        assertEquals(listOf(DeviceIdentifier.BES_OTA_UUID), boatBes.rfcommUuids)

        val boat = DeviceIdentifier.identify("Airdopes 141 ANC", emptyList())
        assertEquals(DriverFamily.CHIPSET_PROBE, boat.family)

        val hints = DeviceIdentifier.fingerprintUuids(
            listOf("0000ae00-0000-1000-8000-00805f9b34fb", DeviceIdentifier.FAST_PAIR_UUID),
        )
        assertEquals(listOf(ChipsetHint.JIELI_RCSP, ChipsetHint.GOOGLE_FAST_PAIR), hints)
    }

    @Test
    fun `unknown device falls back to universal layer`() {
        val watch = DeviceIdentifier.identify("CMF Watch Pro 2-41CC", emptyList())
        assertEquals(DriverFamily.UNIVERSAL_ONLY, watch.family)

        val unknown = DeviceIdentifier.identify("Generic Earbuds", listOf(DeviceIdentifier.SPP_UUID))
        assertEquals(DriverFamily.UNIVERSAL_ONLY, unknown.family)
    }
}
