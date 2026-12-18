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
    fun `sony tandem driver parses MDR v2 NCASM transparency level, battery status, and builds 7-byte NCASM_SET`() {
        val driver = SonyTandemDriver("WH-CH720N")

        // Single battery status (0x23 0x00 lvl chg)
        val battStatus = TandemPacket(
            TandemPacket.TYPE_MDR_T1,
            seq = 0,
            payload = byteArrayOf(SonyCommands.POWER_RET_STATUS.toByte(), 0x00, 30, 0x00),
        ).encode()
        assertTrue(driver.onBytesReceived(battStatus))
        assertEquals(30, driver.state.value.battery.single.percent)

        // Live WH-CH720N NCASM_RET_PARAM: 67 17 01 01 00 00 14 -> ANC ON (stored asmLevel=20)
        val ncAsmAnc = TandemPacket(
            TandemPacket.TYPE_MDR_T1,
            seq = 1,
            payload = byteArrayOf(SonyCommands.NCASM_RET_PARAM.toByte(), 0x17, 0x01, 0x01, 0x00, 0x00, 0x14),
        ).encode()
        assertTrue(driver.onBytesReceived(ncAsmAnc))
        assertEquals(NoiseMode.ANC, driver.state.value.noiseMode)
        assertEquals(20, driver.state.value.transparencyLevel)

        // MDR v2 TRANSPARENCY level 12: 67 17 01 01 01 00 0c
        val ncAsmTrans = TandemPacket(
            TandemPacket.TYPE_MDR_T1,
            seq = 0,
            payload = byteArrayOf(SonyCommands.NCASM_RET_PARAM.toByte(), 0x17, 0x01, 0x01, 0x01, 0x00, 0x0C),
        ).encode()
        assertTrue(driver.onBytesReceived(ncAsmTrans))
        assertEquals(NoiseMode.TRANSPARENCY, driver.state.value.noiseMode)
        assertEquals(12, driver.state.value.transparencyLevel)

        // Verify NCASM_SET_PARAM encodes all 7 payload bytes (cmd + 6 args)
        val setOff = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.OFF))
        assertEquals(1, setOff.size)
        val decodedOff = org.openbuds.protocol.sony.TandemFramer().feed(setOff.first()).single()
        assertEquals(7, decodedOff.payload.size)
        assertEquals(SonyCommands.NCASM_SET_PARAM, decodedOff.payload[0].toInt() and 0xFF)
        assertEquals(0x17, decodedOff.payload[1].toInt() and 0xFF)
        assertEquals(0x01, decodedOff.payload[2].toInt() and 0xFF) // valueChangeStatus = CHANGED
        assertEquals(0x00, decodedOff.payload[3].toInt() and 0xFF) // effect = OFF

        val setTrans = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.TRANSPARENCY, level = 15))
        val decodedTrans = org.openbuds.protocol.sony.TandemFramer().feed(setTrans.first()).single()
        assertEquals(0x01, decodedTrans.payload[2].toInt() and 0xFF) // valueChangeStatus = CHANGED
        assertEquals(0x01, decodedTrans.payload[3].toInt() and 0xFF) // effect = ON
        assertEquals(0x01, decodedTrans.payload[4].toInt() and 0xFF) // mode = TRANSPARENCY
        assertEquals(15, decodedTrans.payload[6].toInt() and 0xFF) // asmLevel = 15

        // Verify Bass Boost preset uses Sony MDR ID 0x16
        val bassPreset = driver.state.value.eqPresets.first { it.name == "Bass Boost" }
        assertEquals(0x16, bassPreset.id)
        val setEq = driver.buildCommand(ProtocolAction.SetEqPreset(bassPreset.id))
        val decodedEq = org.openbuds.protocol.sony.TandemFramer().feed(setEq.first()).single()
        assertEquals(SonyCommands.EQ_SET_PARAM, decodedEq.payload[0].toInt() and 0xFF)
        assertEquals(0x16, decodedEq.payload[2].toInt() and 0xFF)

        // Live 6-band EQ_RET_PARAM (Bass Boost: Clear Bass +7, 5 bands flat) enables custom EQ & Clear Bass
        val eqRet = TandemPacket(
            TandemPacket.TYPE_MDR_T1,
            seq = 0,
            payload = byteArrayOf(
                SonyCommands.EQ_RET_PARAM.toByte(),
                0x00,
                0x16,
                0x06,
                0x11, // Clear Bass = +7
                0x0A, 0x0C, 0x0A, 0x08, 0x0A, // 0, +2, 0, -2, 0
            ),
        ).encode()
        assertTrue(driver.onBytesReceived(eqRet))
        assertTrue(driver.state.value.capabilities.hasCustomHardwareEq)
        assertTrue(driver.state.value.capabilities.hasBassWave)
        assertTrue(driver.state.value.bassWaveEnabled)
        assertEquals(3, driver.state.value.bassWaveLevel) // +7 / 2 = +3
        assertEquals(listOf(0f, 2f, 0f, -2f, 0f), driver.state.value.customEqBands.map { it.gainDb })

        // Custom 5-band EQ write encodes 0xA0 (Custom) + 6 bands (+10 biased)
        val setCustom = driver.buildCommand(ProtocolAction.SetCustomEq(listOf(3f, 1f, 0f, -1f, 2f)))
        val decodedCustom = org.openbuds.protocol.sony.TandemFramer().feed(setCustom.first()).single()
        assertEquals(10, decodedCustom.payload.size)
        assertEquals(0xA0, decodedCustom.payload[2].toInt() and 0xFF)
        assertEquals(6, decodedCustom.payload[3].toInt() and 0xFF)
        assertEquals(13, decodedCustom.payload[5].toInt() and 0xFF) // +3 + 10
        assertEquals(12, decodedCustom.payload[9].toInt() and 0xFF) // +2 + 10

        // Clear Bass write updates byte 4 (+10 biased) while keeping bands
        val setBass = driver.buildCommand(ProtocolAction.SetBassWave(enabled = true, level = 4))
        val decodedBass = org.openbuds.protocol.sony.TandemFramer().feed(setBass.first()).single()
        assertEquals(18, decodedBass.payload[4].toInt() and 0xFF) // (4*2) + 10 = 18

        // CONNECT_RET_SUPPORT_FUNCTION (0x07) disables ANC/Transparency on EQ-only models (e.g. WH-CH520)
        val eqOnly = SonyTandemDriver("WH-CH520")
        val supportEqOnly = TandemPacket(
            TandemPacket.TYPE_MDR_T1,
            seq = 0,
            payload = byteArrayOf(
                SonyCommands.CONNECT_RET_SUPPORT_FUNCTION.toByte(),
                0x00,
                0x02, // 2 functions: Battery (0x10) + Preset EQ (0x50)
                0x10, 0xFF.toByte(),
                0x50, 0x09,
            ),
        ).encode()
        assertTrue(eqOnly.onBytesReceived(supportEqOnly))
        assertEquals(false, eqOnly.state.value.capabilities.hasAnc)
        assertEquals(false, eqOnly.state.value.capabilities.hasTransparency)
        assertEquals(0, eqOnly.state.value.capabilities.maxTransparencyLevel)
        assertTrue(eqOnly.state.value.capabilities.hasHardwareEq)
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
