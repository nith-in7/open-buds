// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.EarbudState

class SystemBatteryFallbackTest {
    @Test
    fun `falls back to system HFP battery when driver has no battery telemetry`() {
        val base = EarbudState(connected = true, deviceName = "NOISE EARBUDS")
        val merged = combineDriverDisplayState(base, systemBatteryPercent = 90, stickyError = null)
        assertEquals(90, merged.battery.single.percent)
        assertNull(merged.battery.left.percent)
        assertNull(merged.battery.right.percent)
    }

    @Test
    fun `prefers protocol L R telemetry over system HFP battery`() {
        val base = EarbudState(
            connected = true,
            battery = BatteryStatus(left = BatteryUnit(80), right = BatteryUnit(85), case = BatteryUnit(60)),
        )
        val merged = combineDriverDisplayState(base, systemBatteryPercent = 90, stickyError = "link timeout")
        assertEquals(80, merged.battery.left.percent)
        assertEquals(85, merged.battery.right.percent)
        assertNull(merged.battery.single.percent)
        assertEquals("link timeout", merged.lastError)
    }

    @Test
    fun `ignores out of range system battery values`() {
        val base = EarbudState(connected = true)
        assertNull(combineDriverDisplayState(base, systemBatteryPercent = -1).battery.single.percent)
        assertNull(combineDriverDisplayState(base, systemBatteryPercent = 120).battery.single.percent)
    }

    @Test
    fun `merges Fast Pair L R Case snapshot while preserving protocol values`() {
        val partialProtocol = EarbudState(
            connected = true,
            battery = BatteryStatus(left = BatteryUnit(90), right = BatteryUnit(70), case = BatteryUnit(null)),
        )
        val fastPair = SystemBatterySnapshot(
            single = 80,
            left = BatteryUnit(85, charging = false),
            right = BatteryUnit(65, charging = false),
            case = BatteryUnit(55, charging = true),
        )
        val mergedPartial = combineDriverDisplayState(partialProtocol, fastPair)
        assertEquals(90, mergedPartial.battery.left.percent)
        assertEquals(70, mergedPartial.battery.right.percent)
        assertEquals(55, mergedPartial.battery.case.percent)
        assertEquals(true, mergedPartial.battery.case.charging)
        assertNull(mergedPartial.battery.single.percent)

        val emptyProtocol = EarbudState(connected = true)
        val mergedFull = combineDriverDisplayState(emptyProtocol, fastPair)
        assertEquals(85, mergedFull.battery.left.percent)
        assertEquals(65, mergedFull.battery.right.percent)
        assertEquals(55, mergedFull.battery.case.percent)
        assertNull(mergedFull.battery.single.percent)

        // When vendor driver already owns split battery and reports a bud null (docked),
        // stale connect-time system L/R metadata must NOT clobber the docked null value.
        val dockedProtocol = EarbudState(
            connected = true,
            battery = BatteryStatus(left = BatteryUnit(null), right = BatteryUnit(80), case = BatteryUnit(60)),
        )
        val mergedDocked = combineDriverDisplayState(
            driverState = dockedProtocol,
            systemBattery = fastPair,
            hasVendorSplitBattery = true,
        )
        assertNull(mergedDocked.battery.left.percent)
        assertEquals(80, mergedDocked.battery.right.percent)
    }
}
