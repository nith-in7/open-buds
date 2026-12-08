// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.fastpair.FastPairStream

class FastPairStreamTest {
    @Test
    fun `parses fast pair split battery and charging flags`() {
        // Group 0x03, Code 0x03, Len 0x0003, Data: L=100% (0x64), R=95%+chg (0x80|95 = 0xDF), Case=10% (0x0A)
        val wire = byteArrayOf(0x03, 0x03, 0x00, 0x03, 0x64, 0xDF.toByte(), 0x0A)
        val (msgs, used) = FastPairStream.split(wire)
        assertEquals(wire.size, used)
        assertEquals(1, msgs.size)

        val battery = FastPairStream.parseBattery(msgs[0])
        assertNotNull(battery)
        assertEquals(100, battery!!.left.percent)
        assertFalse(battery.left.charging)
        assertEquals(95, battery.right.percent)
        assertTrue(battery.right.charging)
        assertEquals(10, battery.case.percent)
        assertFalse(battery.case.charging)
        assertEquals(95, battery.single.percent)
    }

    @Test
    fun `handles unknown battery byte 0x7F and partial buffered reads`() {
        val full = byteArrayOf(
            0x03, 0x01, 0x00, 0x03, 0xB3.toByte(), 0x0F, 0xF2.toByte(),
            0x03, 0x03, 0x00, 0x03, 0x7F, 0x32, 0xFF.toByte(),
        )
        // Only send first packet + partial second header
        val (msgs1, used1) = FastPairStream.split(full, size = 10)
        assertEquals(1, msgs1.size)
        assertEquals(7, used1)
        assertEquals("b30ff2", FastPairStream.parseModelId(msgs1[0]))

        val remainder = full.copyOfRange(used1, full.size)
        val (msgs2, used2) = FastPairStream.split(remainder)
        assertEquals(1, msgs2.size)
        assertEquals(remainder.size, used2)

        val battery = FastPairStream.parseBattery(msgs2[0])!!
        assertNull(battery.left.percent)
        assertFalse(battery.left.charging)
        assertEquals(50, battery.right.percent)
        assertNull(battery.case.percent)
        assertTrue(battery.case.charging)
    }
}
