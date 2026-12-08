// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.demo.DemoDriver
import org.openbuds.protocol.jieli.JieliRcspDriver

class ProtocolRegistryTest {
    @Test
    fun `resolves transport specs and driver plugins across RFCOMM and BLE GATT`() {
        val catalog = DeviceCatalogParser.loadBundled()
        assertTrue(catalog.brands.containsAll(listOf("boAt", "CMF by Nothing", "Nothing", "Jabra")))

        val supremeSpec = catalog.findModel("Airdopes Supreme")!!
        assertEquals(UiFormFactor.TWS_STEM_CASE, supremeSpec.ui.formFactor)
        val besFactory = ProtocolRegistry.resolve(
            DeviceFingerprint("Airdopes Supreme", sdpUuids = listOf(DeviceIdentifier.BES_OTA_UUID)),
            supremeSpec,
        )
        assertNotNull(besFactory)
        assertEquals("bes_tota_v2", besFactory!!.protocolId)
        val besTransport = besFactory.transportSpec(DeviceFingerprint("Airdopes Supreme"), supremeSpec)
        assertTrue(besTransport is TransportSpec.Rfcomm && besTransport.preferInsecure)

        // JieLi BLE GATT plugin matches 0xAE00 without touching UI or connection manager
        val jieliFp = DeviceFingerprint(
            name = "boAt Airdopes 141",
            gattServiceUuids = listOf(JieliRcspDriver.SERVICE_UUID),
        )
        val jieliFactory = ProtocolRegistry.resolve(jieliFp, catalog.findModel("Airdopes 141"))
        assertNotNull(jieliFactory)
        assertEquals("jieli_rcsp", jieliFactory!!.protocolId)
        val jieliTransport = jieliFactory.transportSpec(jieliFp, null)
        assertTrue(jieliTransport is TransportSpec.BleGatt)
    }

    @Test
    fun `jieli RCSP codec enforces WriteGuard and parses TWS battery notifications`() {
        val driver = JieliRcspDriver("Airdopes 141")
        assertEquals(1, driver.onConnect().size)
        // Blocked unsafe opcode must return null
        assertNull(driver.encodeCommand(0xF0.toByte()))

        // Valid RCSP FE DC BA flags opCode(0x09) len(u16BE=8) seq common(0xFF) TLV(len=5, attr=0x0A TWS, L=88, R=92, C=64) EF
        val notif = byteArrayOf(
            0xFE.toByte(), 0xDC.toByte(), 0xBA.toByte(),
            0x00, 0x09, 0x00, 0x08,
            0x01, 0xFF.toByte(), 0x05, 0x0A, 88, 92, 64, 0x00,
            0xEF.toByte(),
        )
        assertTrue(driver.onBytesReceived(notif))
        assertEquals(88, driver.state.value.battery.left.percent)
        assertEquals(92, driver.state.value.battery.right.percent)
        assertEquals(64, driver.state.value.battery.case.percent)
    }

    @Test
    fun `DemoDriver runs full EarbudDriver actions from catalog models`() {
        val prime = DeviceCatalogParser.loadBundled().findModel("Airdopes Prime 700 ANC")!!
        val demo = DemoDriver.forCatalogModel(prime)
        assertEquals(UiFormFactor.TWS_STEM_CASE, demo.state.value.formFactor)
        assertTrue(demo.state.value.capabilities.hasAnc)

        demo.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.TRANSPARENCY))
        assertEquals(NoiseMode.TRANSPARENCY, demo.state.value.noiseMode)
        demo.buildCommand(ProtocolAction.SetEqPreset(2))
        assertEquals(2, demo.state.value.activeEqPresetId)
    }

    @Test
    fun `renamed Jabra Elite 10 with 0xFF01 UUID resolves to JABRA_GNP rather than Bluetrum`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val elite10 = catalog.findModel("Jabra Elite 10")
        assertNotNull(elite10)

        val renamedFp = DeviceFingerprint(
            name = "SANDY",
            address = "50:C2:75:2B:93:3B",
            sdpUuids = listOf(
                "0000ff01-0000-1000-8000-00805f9b34fb",
                DeviceIdentifier.SPP_UUID,
            ),
        )
        assertEquals(DriverFamily.JABRA_GNP, ProtocolRegistry.resolve(renamedFp, elite10)?.family)
        assertEquals(DriverFamily.JABRA_GNP, ProtocolRegistry.resolve(renamedFp, null)?.family)
        assertEquals(DriverFamily.JABRA_GNP, DeviceIdentifier.identify("SANDY", renamedFp.sdpUuids, renamedFp.address).family)
    }
}
