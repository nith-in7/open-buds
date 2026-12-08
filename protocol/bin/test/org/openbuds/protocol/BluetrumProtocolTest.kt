// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.bluetrum.AbMateCommands
import org.openbuds.protocol.bluetrum.AbMateFramer
import org.openbuds.protocol.bluetrum.BluetrumAbMateDriver
import org.openbuds.protocol.catalog.DeviceCatalogParser

class BluetrumProtocolTest {

    @Test
    fun `framer encodes and decodes AB-Mate packet with SPP CRC16`() {
        val pkt = AbMateCommands.buildPacket(
            cmd = AbMateCommands.CMD_ANC_SET,
            seq = 3,
            payload = byteArrayOf(0x01),
            appendCrc16 = true,
        )
        assertEquals(10, pkt.size) // 7 header + 1 payload + 2 crc
        val frames = AbMateFramer().feed(byteArrayOf(0x00, 0xFF.toByte()) + pkt)
        assertEquals(1, frames.size)
        assertEquals(3, frames[0].seq)
        assertEquals(AbMateCommands.CMD_ANC_SET, frames[0].cmd)
        assertEquals(1, frames[0].payload[0].toInt() and 0xFF)
    }

    @Test
    fun `resolves NOISE EARBUDS to Bluetrum AB-Mate and parses TLV telemetry`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val match = catalog.findModel("NOISE EARBUDS")
        assertEquals("noise_earbuds", match?.id)
        assertEquals(DriverFamily.BLUETRUM_ABMATE, match?.driverFamily)

        val fp = DeviceFingerprint(
            name = "NOISE EARBUDS",
            address = "41:42:1A:CE:B9:80",
            sdpUuids = listOf(DeviceIdentifier.SPP_UUID),
        )
        val factory = ProtocolRegistry.resolve(fp, match)
        assertEquals(DriverFamily.BLUETRUM_ABMATE, factory?.family)

        val driver = BluetrumAbMateDriver("NOISE EARBUDS", match, useSppCrc = true)
        assertEquals(1, driver.onConnect().size)
        // Unverified capabilities stay hidden until real AB-Mate hardware TLVs arrive.
        assertFalse(driver.state.value.capabilities.hasAnc)
        assertFalse(driver.state.value.capabilities.hasTransparency)
        assertFalse(driver.state.value.capabilities.hasLowLatency)
        assertFalse(driver.state.value.capabilities.hasSpatialAudio)
        assertFalse(driver.state.value.capabilities.hasWearDetection)
        assertFalse(driver.state.value.capabilities.hasHardwareEq)
        assertFalse(driver.state.value.capabilities.hasFindMyBuds)

        // DEVICE_INFO_NOTIFY (0x28), RESPONSE (0x02): POWER(L=90, R=85, Box=0xFF->null), FW=1.2.4, ANC=1
        val tlv = byteArrayOf(
            0x01, 0x03, 90, 85, 0xFF.toByte(),
            0x02, 0x03, 0x01, 0x02, 0x04,
            0x0C, 0x01, 0x01,
        )
        val resp = byteArrayOf(
            0xAB.toByte(), 0x23, 0x00,
            AbMateCommands.CMD_DEVICE_INFO_GET.toByte(),
            AbMateCommands.TYPE_RESPONSE.toByte(),
            0x00,
            tlv.size.toByte(),
        ) + tlv
        assertTrue(driver.onBytesReceived(resp))
        assertEquals(90, driver.state.value.battery.left.percent)
        assertEquals(85, driver.state.value.battery.right.percent)
        assertNull(driver.state.value.battery.case.percent)
        assertEquals("1.2.4", driver.state.value.firmware)
        assertEquals(NoiseMode.ANC, driver.state.value.noiseMode)
        assertTrue(driver.state.value.capabilities.hasAnc)
        assertTrue(driver.state.value.capabilities.hasTransparency)
        assertTrue(driver.state.value.capabilities.hasFindMyBuds)
        assertFalse(driver.state.value.capabilities.hasLowLatency)
    }

    @Test
    fun `write guard blocks dangerous AB-Mate opcodes like OTA and Reset`() {
        assertThrows(SecurityException::class.java) {
            AbMateCommands.buildPacket(0x24, 0) // DEVICE_RESET
        }
        assertThrows(SecurityException::class.java) {
            AbMateCommands.buildPacket(0xA0, 0) // OTA_REQ
        }
    }
}
