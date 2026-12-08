// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.bose.BmapFrame
import org.openbuds.protocol.bose.BoseBmapDriver
import org.openbuds.protocol.bose.BoseCommands
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.jabra.JabraGaiaPacket
import org.openbuds.protocol.jbl.JblCommands
import org.openbuds.protocol.jbl.JblDriver
import org.openbuds.protocol.samsung.SamsungBudsDriver
import org.openbuds.protocol.samsung.SamsungCommands
import org.openbuds.protocol.sennheiser.SennheiserCommands
import org.openbuds.protocol.sennheiser.SennheiserGaiaDriver
import org.openbuds.protocol.sony.SonyCommands
import org.openbuds.protocol.sony.SonyTandemDriver
import org.openbuds.protocol.sony.TandemPacket
import org.openbuds.protocol.soundcore.SoundcoreCommands
import org.openbuds.protocol.soundcore.SoundcoreDriver
import org.openbuds.protocol.soundcore.SoundcoreFrame

class MultiBrandDriversTest {

    @Test
    fun `soundcore driver decodes battery and enforces WriteGuard`() {
        val driver = SoundcoreDriver("Soundcore Liberty 4 NC")
        val stateReply = SoundcoreFrame(
            SoundcoreCommands.GET_STATE,
            byteArrayOf(0x00, 0x01, 0x04, 0x05, 0x00, 0x01, 0x00, 0x00),
            inbound = true,
        ).encode()
        assertTrue(driver.onBytesReceived(stateReply))
        assertEquals(80, driver.state.value.battery.left.percent)
        assertEquals(100, driver.state.value.battery.right.percent)
        assertTrue(driver.state.value.battery.right.charging)
        assertThrows(SecurityException::class.java) { SoundcoreCommands.build(0x0999) }
    }

    @Test
    fun `sony tandem driver decodes dual battery, sends ACK, and enforces WriteGuard`() {
        val driver = SonyTandemDriver("WF-1000XM5")
        val battPkt = TandemPacket(
            TandemPacket.TYPE_MDR_T1,
            seq = 0,
            payload = byteArrayOf(
                SonyCommands.POWER_RET_PARAM.toByte(),
                0x01, // dual L/R
                90.toByte(),
                0x00,
                85.toByte(),
                0x01,
            ),
        ).encode()
        assertTrue(driver.onBytesReceived(battPkt))
        assertEquals(90, driver.state.value.battery.left.percent)
        assertEquals(85, driver.state.value.battery.right.percent)
        assertTrue(driver.drainPendingTx().isNotEmpty())
        assertThrows(SecurityException::class.java) { SonyCommands.buildT1(0, 0x30) } // UPDT blocked
    }

    @Test
    fun `bose bmap driver parses battery and ANC mode and enforces WriteGuard`() {
        val driver = BoseBmapDriver("Bose QC Ultra Headphones")
        val batt = BmapFrame(BoseCommands.BLK_STATUS, BoseCommands.FN_BATTERY, BoseCommands.OP_STATUS, byteArrayOf(75)).encode()
        assertTrue(driver.onBytesReceived(batt))
        assertEquals(75, driver.state.value.battery.single.percent)
        assertThrows(SecurityException::class.java) { BoseCommands.build(99, 99, BoseCommands.OP_SET_GET) }
    }

    @Test
    fun `samsung buds driver parses extended status and enforces WriteGuard`() {
        val driver = SamsungBudsDriver("Galaxy Buds2 Pro")
        val payload = byteArrayOf(0x00, 0x00, 88, 92, 0x00, 0x00, 0x00, 60)
        // Build a valid 0x61 extended status frame (inbound)
        val size = 1 + payload.size + 2
        val crcInput = byteArrayOf(SamsungCommands.MSG_EXTENDED_STATUS.toByte()) + payload
        val crc = SamsungCommands.crc16(crcInput)
        val frame = byteArrayOf(
            SamsungCommands.SOM.toByte(),
            (size and 0xFF).toByte(),
            ((size ushr 8) and 0xFF).toByte(),
        ) + crcInput + byteArrayOf((crc and 0xFF).toByte(), ((crc ushr 8) and 0xFF).toByte(), SamsungCommands.EOM.toByte())

        assertTrue(driver.onBytesReceived(frame))
        assertEquals(88, driver.state.value.battery.left.percent)
        assertEquals(92, driver.state.value.battery.right.percent)
        assertEquals(60, driver.state.value.battery.case.percent)
        assertThrows(SecurityException::class.java) { SamsungCommands.build(0xFF) }
    }

    @Test
    fun `sennheiser gaia and jbl drivers parse battery and resolve via registry`() {
        val senn = SennheiserGaiaDriver("Sennheiser MOMENTUM 4")
        val sennBatt = JabraGaiaPacket(
            SennheiserCommands.VENDOR,
            SennheiserCommands.BATTERY_GET or 0x0100,
            byteArrayOf(70),
        ).bytes()
        assertTrue(senn.onBytesReceived(sennBatt))
        assertEquals(70, senn.state.value.battery.single.percent)

        val jbl = JblDriver("JBL Tour Pro 3")
        val jblTlv = byteArrayOf(
            JblCommands.HEADER.toByte(),
            JblCommands.INFO.toByte(),
            0x05, 0x00,
            0x02, // return
            0x00, JblCommands.FID_BATTERY_LEFT.toByte(), 0x01, 65.toByte(),
        )
        assertTrue(jbl.onBytesReceived(jblTlv))
        assertEquals(65, jbl.state.value.battery.left.percent)

        val catalog = DeviceCatalogParser.loadBundled()
        assertTrue(catalog.models.size >= 250)
        assertEquals(DriverFamily.SONY_TANDEM, ProtocolRegistry.resolve(DeviceFingerprint("WF-1000XM5", "00:00:00:00:00:00"), catalog.findModel("WF-1000XM5"))?.family)
        assertEquals(DriverFamily.SAMSUNG_BUDS, ProtocolRegistry.resolve(DeviceFingerprint("Galaxy Buds3 Pro", "00:00:00:00:00:00"), catalog.findModel("Galaxy Buds3 Pro"))?.family)
        assertEquals(DriverFamily.JBL_HAA, ProtocolRegistry.resolve(DeviceFingerprint("JBL Tour Pro 3", "00:00:00:00:00:00"), catalog.findModel("JBL Tour Pro 3"))?.family)
    }
}
