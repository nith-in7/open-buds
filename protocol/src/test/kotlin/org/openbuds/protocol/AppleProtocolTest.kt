// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.apple.AppleAapCommands
import org.openbuds.protocol.apple.AppleAapDriver
import org.openbuds.protocol.apple.AppleContinuityAdvert
import org.openbuds.protocol.catalog.DeviceCatalogParser

class AppleProtocolTest {

    @Test
    fun `continuity advert parses AirPods Pro 2 battery, charging, and AirPods Max single battery`() {
        // AirPods Pro 2 (0x1420), status=0x20 (not flipped: lo=left=80%, hi=right=90%), charge=0x05 (left+case), case=50%
        val pro2Advert = byteArrayOf(
            0x07, 0x19, 0x01,
            0x14, 0x20,
            0x20,
            0x98.toByte(),
            0x55,
        )
        val parsed = AppleContinuityAdvert.parse(pro2Advert)!!
        assertEquals("AirPods Pro 2", parsed.modelName)
        assertEquals(80, parsed.leftPercent)
        assertEquals(90, parsed.rightPercent)
        assertEquals(50, parsed.casePercent)
        assertTrue(parsed.leftCharging)
        assertFalse(parsed.rightCharging)
        assertTrue(parsed.caseCharging)

        // AirPods Max (0x0A20), single battery 70%
        val maxAdvert = byteArrayOf(
            0x07, 0x19, 0x01,
            0x0A, 0x20,
            0x20,
            0xF7.toByte(),
            0x0F,
        )
        val parsedMax = AppleContinuityAdvert.parse(maxAdvert)!!
        assertTrue(parsedMax.isHeadphones)
        assertEquals(70, parsedMax.toBatteryStatus().single.percent)
    }

    @Test
    fun `aap driver decodes battery, ear detection, listening mode, and blocks never_send controls`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val spec = catalog.findModel("AirPods Pro 2 (USB-C)")
        assertEquals("apple_aap", spec?.protocolId)
        assertEquals(DriverFamily.APPLE_AAP, spec?.driverFamily)

        val driver = AppleAapDriver("AirPods Pro 2 (USB-C)", spec)
        assertEquals(3, driver.onConnect().size)

        // AAP Battery opcode 0x04: count=2 -> Left (0x04) 85% not chg, Case (0x08) 40% charging
        val battPkt = AppleAapCommands.HEADER + byteArrayOf(
            0x04, 0x00,
            0x02,
            0x04, 0x01, 85, 0x00, 0x01,
            0x08, 0x01, 40, 0x01, 0x01,
        )
        assertTrue(driver.onBytesReceived(battPkt))
        assertEquals(85, driver.state.value.battery.left.percent)
        assertEquals(40, driver.state.value.battery.case.percent)
        assertTrue(driver.state.value.battery.case.charging)

        // Listening Mode -> Adaptive (control 0x0D = 4)
        val cmd = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.ANC, AncSubMode.ADAPTIVE))
        assertEquals(1, cmd.size)
        val (op, data) = AppleAapCommands.parsePacket(cmd.first())!!
        assertEquals(AppleAapCommands.OP_CONTROL, op)
        assertEquals(AppleAapCommands.CTRL_LISTENING_MODE, data[0].toInt() and 0xFF)
        assertEquals(4, data[1].toInt() and 0xFF)

        // WriteGuard blocks never_send control 0x20 (auto-connect)
        assertThrows(SecurityException::class.java) {
            AppleAapCommands.buildControl(0x20, 1)
        }
    }

    @Test
    fun `registry resolves AirPods by AAP UUID or name`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val fp = DeviceFingerprint(
            name = "Sandy's AirPods Pro",
            address = "11:22:33:44:55:66",
            sdpUuids = listOf(DeviceIdentifier.APPLE_AAP_UUID),
        )
        val factory = ProtocolRegistry.resolve(fp, catalog.findModel(fp.name))
        assertEquals(DriverFamily.APPLE_AAP, factory?.family)
    }
}
