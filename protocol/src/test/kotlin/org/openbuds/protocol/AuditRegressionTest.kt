// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.jabra.JabraGaiaDriver
import org.openbuds.protocol.jabra.JabraGaiaPacket
import org.openbuds.protocol.jbl.JblCommands
import org.openbuds.protocol.jbl.JblDriver
import org.openbuds.protocol.sennheiser.SennheiserCommands
import org.openbuds.protocol.sennheiser.SennheiserGaiaDriver
import org.openbuds.protocol.sony.SonyCommands
import org.openbuds.protocol.sony.SonyTandemDriver
import org.openbuds.protocol.sony.TandemPacket

class AuditRegressionTest {

    @Test
    fun `catalog findModel rejects ambiguous short and substring names`() {
        val catalog = DeviceCatalogParser.loadBundled()
        for (ambiguous in listOf("A", "Buds", "Pro", "Ear", "Max", "Lite", "Sound", "Gear Active")) {
            assertNull(catalog.findModel(ambiguous), "Expected null for '$ambiguous'")
        }
        assertEquals("oneplus_bullets_wireless_z3", catalog.findModel("OnePlus Bullets Wireless Z3")?.id)
        assertEquals("jabra_elite_10", catalog.findModel("Jabra Elite 10")?.id)
    }

    @Test
    fun `modelSpec hasFeature matches canonical and raw feature slugs`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val z3 = catalog.findModel("OnePlus Bullets Wireless Z3")!!
        assertTrue(z3.hasFeature("equalizer"))
        assertTrue(z3.hasFeature("spatial_audio"))
        assertFalse(z3.hasFeature("in_ear"))

        val elite10 = catalog.findModel("Jabra Elite 10")!!
        assertTrue(elite10.hasFeature("in_ear"))
        assertTrue(elite10.hasFeature("in_ear_detection"))
        assertTrue(elite10.hasFeature("touch_controls"))
        assertTrue(elite10.hasFeature("touch_customization"))

        val cmf = catalog.findModel("CMF Buds Pro 2")!!
        assertTrue(cmf.hasFeature("low_latency"))
        assertTrue(cmf.hasFeature("beast_mode"))

        val airdopes = catalog.findModel("Airdopes Supreme")!!
        assertTrue(airdopes.hasFeature("in_ear"))
        assertTrue(airdopes.hasFeature("touch_controls"))
    }

    @Test
    fun `sennheiser gaia rejects TYPE_ERROR and resets noiseMode to OFF`() {
        val driver = SennheiserGaiaDriver("Sennheiser MOMENTUM 4")
        val errorPkt = JabraGaiaPacket(
            SennheiserCommands.VENDOR,
            SennheiserCommands.BATTERY_GET or 0x0180, // TYPE_ERROR
            byteArrayOf(0x01),
        ).bytes()
        assertFalse(driver.onBytesReceived(errorPkt))
        assertNull(driver.state.value.battery.single.percent)

        val ancOn = JabraGaiaPacket(
            SennheiserCommands.VENDOR,
            SennheiserCommands.ANC_GET or 0x0100,
            byteArrayOf(0x01),
        ).bytes()
        assertTrue(driver.onBytesReceived(ancOn))
        assertEquals(NoiseMode.ANC, driver.state.value.noiseMode)

        val ancOff = JabraGaiaPacket(
            SennheiserCommands.VENDOR,
            SennheiserCommands.ANC_GET or 0x0100,
            byteArrayOf(0x00),
        ).bytes()
        assertTrue(driver.onBytesReceived(ancOff))
        assertEquals(NoiseMode.OFF, driver.state.value.noiseMode)

        assertThrows(SecurityException::class.java) {
            SennheiserCommands.build(0x0200)
        }
    }

    @Test
    fun `battery sentinel 0xFF and 0x7F map to null rather than 100 percent`() {
        val jbl = JblDriver("JBL Tour Pro 3")
        val jblTlv = byteArrayOf(
            JblCommands.HEADER.toByte(),
            JblCommands.INFO.toByte(),
            0x09, 0x00,
            0x02,
            0x00, JblCommands.FID_BATTERY_LEFT.toByte(), 0x01, 0xFF.toByte(),
            0x00, JblCommands.FID_BATTERY_RIGHT.toByte(), 0x01, 0x7F.toByte(),
        )
        jbl.onBytesReceived(jblTlv)
        assertNull(jbl.state.value.battery.left.percent)
        assertNull(jbl.state.value.battery.right.percent)

        val sony = SonyTandemDriver("WF-1000XM5")
        val sonyUnknown = TandemPacket(
            TandemPacket.TYPE_MDR_T1,
            seq = 0,
            payload = byteArrayOf(SonyCommands.POWER_RET_PARAM.toByte(), 0x00, 0xFF.toByte(), 0x00),
        ).encode()
        sony.onBytesReceived(sonyUnknown)
        assertNull(sony.state.value.battery.single.percent)
    }

    @Test
    fun `jabra gaia ignores write ACKs on RX and restricts capabilities`() {
        val gaia = JabraGaiaDriver("Jabra Elite 4")
        assertFalse(gaia.state.value.capabilities.hasHardwareEq)
        assertEquals(0, gaia.state.value.capabilities.maxTransparencyLevel)

        gaia.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.ANC))
        assertEquals(NoiseMode.ANC, gaia.state.value.noiseMode)

        // Response to SET (feature=10, op=5) with [0x00] status OK must NOT reset noiseMode to OFF
        val setAck = JabraGaiaPacket(
            vendor = JabraGaiaPacket.VENDOR_JABRA,
            packedCommand = (10 shl 9) or (JabraGaiaPacket.TYPE_RESPONSE shl 7) or 5,
            payload = byteArrayOf(0x00),
        ).bytes()
        assertFalse(gaia.onBytesReceived(setAck))
        assertEquals(NoiseMode.ANC, gaia.state.value.noiseMode)
    }
}
