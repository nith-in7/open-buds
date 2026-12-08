// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.boat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.AncSubMode
import org.openbuds.protocol.DriverFamily

class BoatCatalogTest {
    @Test
    fun `loads bundled catalog JSON and resolves per-model boAt features`() {
        val catalog = BoatCatalogParser.loadBundled()
        assertEquals(2, catalog.schemaVersion)
        assertTrue(catalog.models.size >= 50, "Expected full multi-brand catalog, got ${catalog.models.size}")

        val supreme = catalog.findModel("Airdopes Supreme")
        assertNotNull(supreme)
        val supremeCaps = supreme!!.toCapabilities()
        assertFalse(supremeCaps.hasAnc)
        assertTrue(supremeCaps.hasWearDetection)
        assertTrue(supremeCaps.hasSpatialAudio)
        assertTrue(supremeCaps.hasTouchCustomization)

        val prime700 = catalog.findModel("Airdopes Prime 700 ANC")
        assertNotNull(prime700)
        val primeCaps = prime700!!.toCapabilities()
        assertTrue(primeCaps.hasAnc)
        assertTrue(primeCaps.hasTransparency)
        assertEquals(listOf(AncSubMode.HIGH, AncSubMode.MID, AncSubMode.LOW), primeCaps.supportedAncSubModes)
        assertTrue(primeCaps.hasLowLatency)
        assertTrue(primeCaps.hasHardwareEq)
        assertTrue(primeCaps.hasCustomHardwareEq)

        val zenith = catalog.findModel("Nirvana Zenith Pro")
        assertNotNull(zenith)
        assertEquals(3, zenith!!.ancOffByte)

        // Longest substring precedence: Nirvana Ion ANC Pro must beat Nirvana Ion
        val ionPro = catalog.findModel("boAt Nirvana Ion ANC Pro")
        assertEquals("nirvana_ion_anc_pro", ionPro?.id)
    }

    @Test
    fun `round-trips catalog JSON and parses vendor-shaped metadata payloads`() {
        val original = BoatCatalogParser.loadBundled()
        val serialized = original.toJsonString(pretty = true)
        val reparsed = BoatCatalogParser.parse(serialized, sourceOverride = "server")
        assertEquals("server", reparsed.source)
        assertEquals(original.models.size, reparsed.models.size)
        assertEquals(original.findModel("Nirvana Crown"), reparsed.findModel("Nirvana Crown"))

        val vendorEnvelopeJson = """
            {
              "updatedAt": "2026-12-01",
              "data": [
                {
                  "hearableName": "Airdopes Ultra X",
                  "hearableBleName": "boAt Airdopes Ultra X",
                  "chipset": "BES2700",
                  "featureList": ["ANC", "Ambient Mode", "ANC Levels", "Beast Mode", "Equalizer", "Spatial Audio", "In-Ear Detection", "Touch Customization"]
                },
                {
                  "hearableName": "Airdopes Lite",
                  "chipset": "JieLi AC697x",
                  "featureList": ["Find My Device"]
                }
              ]
            }
        """.trimIndent()
        val parsedVendor = BoatCatalogParser.parse(vendorEnvelopeJson, sourceOverride = "server")
        assertEquals(2, parsedVendor.models.size)

        val ultra = parsedVendor.findModel("boAt Airdopes Ultra X")!!
        assertEquals(DriverFamily.BOAT_BES, ultra.driverFamily)
        val ultraCaps = ultra.toCapabilities()
        assertTrue(ultraCaps.hasAnc)
        assertTrue(ultraCaps.hasTransparency)
        assertTrue(ultraCaps.hasLowLatency)
        assertTrue(ultraCaps.hasHardwareEq)
        assertTrue(ultraCaps.hasSpatialAudio)
        assertTrue(ultraCaps.hasWearDetection)
        assertTrue(ultraCaps.hasTouchCustomization)

        val lite = parsedVendor.findModel("Airdopes Lite")!!
        assertEquals(DriverFamily.CHIPSET_PROBE, lite.driverFamily)
        assertFalse(lite.toCapabilities().hasAnc)
    }
}
