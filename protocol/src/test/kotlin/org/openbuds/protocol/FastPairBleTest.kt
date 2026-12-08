// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.fastpair.FastPairStream

class FastPairBleTest {

    @Test
    fun `parses BLE 0xFE2C battery data with docked left bud and active right bud`() {
        // flags=0x00, accountKeyFilter(len=4,type=0): 0x40 + 4 bytes, salt(len=1,type=1): 0x11 + 1 byte,
        // batteryShowUi(len=3,type=3): 0x33 + [left=0x7F(docked/unknown), right=80, case=50]
        val serviceData = byteArrayOf(
            0x00,
            0x40, 0x11, 0x22, 0x33, 0x44,
            0x11, 0x5A,
            0x33, 0x7F, 80, 50,
        )

        val batt = FastPairStream.parseBleServiceData(serviceData)
        assertNotNull(batt)
        assertNull(batt!!.left.percent)
        assertFalse(batt.left.charging)
        assertEquals(80, batt.right.percent)
        assertFalse(batt.right.charging)
        assertEquals(50, batt.case.percent)
        assertFalse(batt.case.charging)
    }

    @Test
    fun `parses BLE 0xFE2C silent battery data (type 0x04) with charging flag`() {
        // flags=0x00, batteryHideUi(len=3,type=4): 0x34 + [left=85|0x80(charging), right=80, case=60|0x80]
        val serviceData = byteArrayOf(
            0x00,
            0x34,
            (85 or 0x80).toByte(),
            80,
            (60 or 0x80).toByte(),
        )

        val batt = FastPairStream.parseBleServiceData(serviceData)
        assertNotNull(batt)
        assertEquals(85, batt!!.left.percent)
        assertTrue(batt.left.charging)
        assertEquals(80, batt.right.percent)
        assertFalse(batt.right.charging)
        assertEquals(60, batt.case.percent)
        assertTrue(batt.case.charging)
    }

    @Test
    fun `ignores 3-byte discoverable Model ID advertisement`() {
        val modelIdOnly = byteArrayOf(0x2E, 0xA1.toByte(), 0x17)
        assertNull(FastPairStream.parseBleServiceData(modelIdOnly))
    }

    @Test
    fun `0xFF decodes unknown percent with charging flag and unknown placement`() {
        val unit = FastPairStream.decodeBatteryUnit(0xFF.toByte())
        assertNull(unit.percent)
        assertTrue(unit.charging)
        assertEquals(BudPlacement.UNKNOWN, unit.placement)
    }
}
