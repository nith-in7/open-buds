// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.nothing.NothingCommands
import org.openbuds.protocol.nothing.NothingDriver
import org.openbuds.protocol.nothing.NothingFrame
import org.openbuds.protocol.nothing.NothingParser

class NothingProtocolTest {
    @Test
    fun `CRC-16 MODBUS matches standard check vector`() {
        val check = "123456789".encodeToByteArray()
        assertEquals(0x4B37, NothingFrame.crc16Modbus(check))
    }

    @Test
    fun `parser reassembles fragmented frames and validates CRC`() {
        val driver = NothingDriver("CMF Buds Pro 2")
        val cmdBytes = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.ANC, AncSubMode.ADAPTIVE)).single()
        val parser = NothingParser()

        // Feed byte-by-byte fragments
        assertTrue(parser.feed(cmdBytes.copyOfRange(0, 4)).isEmpty())
        val parsed = parser.feed(cmdBytes.copyOfRange(4, cmdBytes.size))
        assertEquals(1, parsed.size)
        assertEquals(NothingCommands.SET_NOISE_MODE, parsed.single().command)
        assertEquals(0x04, parsed.single().payload[1].toInt() and 0xFF)
    }

    @Test
    fun `parses battery and noise events into state`() {
        val driver = NothingDriver("CMF Buds 2 Plus")

        // Event E001: 3 parts: L=85% (charging), R=90%, Case=40%
        val batReply = NothingFrame(
            command = NothingCommands.EVENT_BATTERY,
            payload = byteArrayOf(3, 2, (85 or 0x80).toByte(), 3, 90, 4, 40),
            control = 0x0120,
            fsn = 1,
        ).bytes()
        assertTrue(driver.onBytesReceived(batReply))
        assertEquals(85, driver.state.value.battery.left.percent)
        assertTrue(driver.state.value.battery.left.charging)
        assertEquals(90, driver.state.value.battery.right.percent)
        assertEquals(40, driver.state.value.battery.case.percent)

        // Event E003: Transparency (7)
        val noiseReply = NothingFrame(
            command = NothingCommands.EVENT_NOISE_MODE,
            payload = byteArrayOf(0x01, 0x07, 0x00, 0x02, 0x01, 0x00),
            control = 0x0120,
            fsn = 2,
        ).bytes()
        assertTrue(driver.onBytesReceived(noiseReply))
        assertEquals(NoiseMode.TRANSPARENCY, driver.state.value.noiseMode)
    }

    @Test
    fun `WriteGuard blocks factory reset and debug opcodes`() {
        val driver = NothingDriver("CMF Buds Pro 2")
        assertFalse(driver.isRawCommandAllowed(NothingCommands.FACTORY_RESET))
        assertFalse(driver.isRawCommandAllowed(0xFC01))
        assertTrue(driver.isRawCommandAllowed(NothingCommands.SET_NOISE_MODE, byteArrayOf(1, 1, 0)))
    }

    @Test
    fun `parses CMF Buds E002 placement events and preserves them across battery polls`() {
        val driver = NothingDriver("CMF Buds")
        // Initial GET_BATTERY (4007): L=60%, R=10% without charging bit
        val getBatt = NothingFrame(
            command = 0x4007,
            payload = byteArrayOf(0x02, 0x02, 0x3C, 0x03, 0x0A),
            control = 0x0160,
            fsn = 3,
        ).bytes()
        assertTrue(driver.onBytesReceived(getBatt))

        // E002: L=0x82 (out of ear), R=0x81 (in case), Case=0x00 (closed)
        val dockRight = NothingFrame(
            command = NothingCommands.EVENT_PLACEMENT,
            payload = byteArrayOf(0x03, 0x02, 0x82.toByte(), 0x03, 0x81.toByte(), 0x04, 0x00),
            control = 0x0100,
            fsn = 0,
        ).bytes()
        assertTrue(driver.onBytesReceived(dockRight))
        assertEquals(false, driver.state.value.battery.left.isInCase)
        assertEquals(true, driver.state.value.battery.right.isInCase)
        assertEquals(false, driver.state.value.leftWorn)
        assertEquals(false, driver.state.value.rightWorn)

        // Subsequent GET_BATTERY poll must preserve Right=inCase placement even without charging bit
        assertTrue(driver.onBytesReceived(getBatt))
        assertEquals(true, driver.state.value.battery.right.isInCase)

        // E002: R=0x8C (in ear), L=0x89 (in open case), Case=0x02 (open)
        val rightInEar = NothingFrame(
            command = NothingCommands.EVENT_PLACEMENT,
            payload = byteArrayOf(0x03, 0x02, 0x89.toByte(), 0x03, 0x8C.toByte(), 0x04, 0x02),
            control = 0x0100,
            fsn = 0,
        ).bytes()
        assertTrue(driver.onBytesReceived(rightInEar))
        assertEquals(true, driver.state.value.battery.left.isInCase)
        assertEquals(false, driver.state.value.battery.right.isInCase)
        assertEquals(true, driver.state.value.rightWorn)
    }
}
