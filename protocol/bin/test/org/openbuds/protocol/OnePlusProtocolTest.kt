// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.catalog.DeviceCatalogParser
import org.openbuds.protocol.oneplus.OnePlusDriver
import org.openbuds.protocol.oneplus.OpoCommands
import org.openbuds.protocol.oneplus.OpoPacketFramer

class OnePlusProtocolTest {

    @Test
    fun `framer encodes and decodes 0xAA LEB128 packets across split chunks`() {
        val frame = OpoCommands.buildPacket(
            cmd = OpoCommands.CMD_SET_FEATURE,
            seq = 0x12,
            payload = byteArrayOf(OpoCommands.FEAT_SPATIAL_SOUND.toByte(), 0x01),
        )
        val framer = OpoPacketFramer()
        val part1 = byteArrayOf(0x00, 0xFF.toByte()) + frame.copyOfRange(0, 4)
        val part2 = frame.copyOfRange(4, frame.size)

        assertTrue(framer.feed(part1).isEmpty())
        val msgs = framer.feed(part2)
        assertEquals(1, msgs.size)
        assertEquals(OpoCommands.CMD_SET_FEATURE, msgs[0].cmd)
        assertEquals(0x12, msgs[0].seq)
        assertEquals(2, msgs[0].payload.size)
        assertEquals(OpoCommands.FEAT_SPATIAL_SOUND, msgs[0].payload[0].toInt() and 0xFF)
        assertEquals(1, msgs[0].payload[1].toInt() and 0xFF)
    }

    @Test
    fun `identifies OnePlus Bullets Wireless Z3 as ONEPLUS_OPO neckband and resolves catalog`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val match = catalog.findModel("OnePlus Bullets Wireless Z3")
        assertEquals("oneplus_bullets_wireless_z3", match?.id)
        assertEquals(UiFormFactor.NECKBAND, match?.ui?.formFactor)
        assertEquals(DriverFamily.ONEPLUS_OPO, match?.driverFamily)

        val fp = DeviceFingerprint(
            name = "OnePlus Bullets Wireless Z3",
            address = "74:05:1D:25:E1:2F",
            sdpUuids = listOf(DeviceIdentifier.OPO_SPP_UUID_PRIMARY),
        )
        val factory = ProtocolRegistry.resolve(fp, match)
        assertEquals(DriverFamily.ONEPLUS_OPO, factory?.family)
        assertEquals("oneplus_opo", factory?.protocolId)
    }

    @Test
    fun `driver parses Z3 product ID, single neckband battery, EQ, and 3D Spatial Audio`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val spec = catalog.findModel("OnePlus Bullets Wireless Z3")
        val driver = OnePlusDriver("OnePlus Bullets Wireless Z3", spec)

        val initFrames = driver.onConnect()
        assertTrue(initFrames.size >= 8)

        // Product ID 051014 -> OnePlus Bullets Wireless Z3
        val pidReply = byteArrayOf(
            0xAA.toByte(), 0x0B, 0x00, 0x00,
            0x03, 0x81.toByte(), 0x01,
            0x04, 0x00,
            0x00, 0x05, 0x10, 0x14,
        )
        assertTrue(driver.onBytesReceived(pidReply) || driver.state.value.modelName == "OnePlus Bullets Wireless Z3")
        assertEquals("OnePlus Bullets Wireless Z3", driver.state.value.modelName)
        assertEquals(UiFormFactor.NECKBAND, driver.state.value.formFactor)

        // Single neckband battery reply (0x8106): status=00, count=01, idx=1, level=85% not charging
        val battReply = byteArrayOf(
            0xAA.toByte(), 0x0B, 0x00, 0x00,
            0x06, 0x81.toByte(), 0xF0.toByte(),
            0x04, 0x00,
            0x00, 0x01, 0x01, 85.toByte(),
        )
        assertTrue(driver.onBytesReceived(battReply))
        assertEquals(85, driver.state.value.battery.single.percent)
        assertFalse(driver.state.value.battery.single.charging)

        // Status reply (0x810D): status=00, count=02, Spatial (0x1B)=1, Game (0x06)=0
        val statusReply = byteArrayOf(
            0xAA.toByte(), 0x0D, 0x00, 0x00,
            0x0D, 0x81.toByte(), 0x05,
            0x06, 0x00,
            0x00, 0x02,
            0x1B, 0x01,
            0x06, 0x00,
        )
        assertTrue(driver.onBytesReceived(statusReply))
        assertTrue(driver.state.value.spatialAudio)
        assertFalse(driver.state.value.lowLatency)

        // EQ reply (0x810F): status=00, mode=13 (Bass -> index 2)
        val eqReply = byteArrayOf(
            0xAA.toByte(), 0x09, 0x00, 0x00,
            0x0F, 0x81.toByte(), 0x06,
            0x02, 0x00,
            0x00, 13.toByte(),
        )
        assertTrue(driver.onBytesReceived(eqReply))
        assertEquals(2, driver.state.value.activeEqPresetId)

        // Build SetSpatialAudio(false) -> 0x0403 [0x1B, 0x00]
        val spatialCmd = driver.buildCommand(ProtocolAction.SetSpatialAudio(false))
        assertEquals(1, spatialCmd.size)
        val parsed = OpoPacketFramer().feed(spatialCmd.first()).single()
        assertEquals(OpoCommands.CMD_SET_FEATURE, parsed.cmd)
        assertEquals(OpoCommands.FEAT_SPATIAL_SOUND, parsed.payload[0].toInt() and 0xFF)
        assertEquals(0, parsed.payload[1].toInt() and 0xFF)
        assertFalse(driver.state.value.spatialAudio)
    }

    @Test
    fun `write guard blocks disallowed OPO opcodes such as OTA`() {
        assertThrows(SecurityException::class.java) {
            OpoCommands.buildPacket(0x0999, 0x01, byteArrayOf(0x01))
        }
    }

    @Test
    fun `Nord Buds 4 Pro uses slot 4-7 ANC submodes, parses LE PID 066814, and handles 0x0401 gestures`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val spec = catalog.findModel("OnePlus Nord Buds 4 Pro")
        val driver = OnePlusDriver("OnePlus Nord Buds 4 Pro", spec)


        // LE Product ID reply: [00, 14, 68, 06] -> "066814"
        val pidReply = rxPacket(OpoCommands.RESP_PRODUCT_ID, 0x02, byteArrayOf(0x00, 0x14, 0x68, 0x06))
        assertTrue(driver.onBytesReceived(pidReply) || driver.state.value.modelName == "OnePlus Nord Buds 4 Pro")
        assertEquals("OnePlus Nord Buds 4 Pro", driver.state.value.modelName)
        assertEquals(
            listOf(AncSubMode.HIGH, AncSubMode.MID, AncSubMode.LOW, AncSubMode.ADAPTIVE),
            driver.state.value.capabilities.supportedAncSubModes,
        )
        assertEquals(listOf("Balanced", "Serenade", "Bass"), driver.state.value.eqPresets.map { it.name })
        assertEquals(10, driver.state.value.customEqBands.size)
        val eqWrite = OpoPacketFramer().feed(driver.buildCommand(ProtocolAction.SetEqPreset(2)).single()).single()
        assertEquals(OpoCommands.CMD_SET_EQ, eqWrite.cmd)
        assertEquals(listOf(0x02), eqWrite.payload.map { it.toInt() and 0xFF })

        fun ancSetPayload(sub: AncSubMode): ByteArray {
            val pkt = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.ANC, subMode = sub)).single()
            return OpoPacketFramer().feed(pkt).single().payload
        }

        // High = bit 4 (0x10), Mid = bit 5 (0x20), Low = bit 6 (0x40), Adaptive/Smart = bit 7 (0x80)
        assertEquals(listOf(0x01, 0x01, 0x10), ancSetPayload(AncSubMode.HIGH).map { it.toInt() and 0xFF })
        assertEquals(listOf(0x01, 0x01, 0x20), ancSetPayload(AncSubMode.MID).map { it.toInt() and 0xFF })
        assertEquals(listOf(0x01, 0x01, 0x40), ancSetPayload(AncSubMode.LOW).map { it.toInt() and 0xFF })
        assertEquals(listOf(0x01, 0x01, 0x80), ancSetPayload(AncSubMode.ADAPTIVE).map { it.toInt() and 0xFF })

        // Parse 0x810C ANC reports (0x0080 Smart/Adaptive, 0x0020 Mid, 0x0008 Off, 0x0100 Transparency)
        fun feedAncReport(lo: Int, hi: Int) {
            val pkt = rxPacket(
                OpoCommands.RESP_ANC,
                0x09,
                byteArrayOf(0x00, 0x01, 0x01, lo.toByte(), hi.toByte()),
            )
            driver.onBytesReceived(pkt)
        }
        feedAncReport(0x80, 0x00)
        assertEquals(NoiseMode.ANC, driver.state.value.noiseMode)
        assertEquals(AncSubMode.ADAPTIVE, driver.state.value.ancSubMode)

        feedAncReport(0x20, 0x00)
        assertEquals(NoiseMode.ANC, driver.state.value.noiseMode)
        assertEquals(AncSubMode.MID, driver.state.value.ancSubMode)

        feedAncReport(0x08, 0x00)
        assertEquals(NoiseMode.OFF, driver.state.value.noiseMode)

        feedAncReport(0x00, 0x01)
        assertEquals(NoiseMode.TRANSPARENCY, driver.state.value.noiseMode)

        // Gesture table 0x8108: status=00, count=2, Left double(1,1,2)->Next(6), Right hold(2,1,4)->ANC(8)
        val keyFnReply = rxPacket(
            OpoCommands.RESP_KEY_FUNCTION,
            0x07,
            byteArrayOf(0x00, 0x02, 0x01, 0x01, 0x02, 0x06, 0x02, 0x01, 0x04, 0x08),
        )
        assertTrue(driver.onBytesReceived(keyFnReply))
        assertTrue(driver.state.value.capabilities.hasTouchCustomization)
        assertEquals(TouchAction.NEXT_TRACK, driver.state.value.touchMappings[TouchGesture.DOUBLE_LEFT])
        assertEquals(TouchAction.NOISE_CONTROL, driver.state.value.touchMappings[TouchGesture.LONG_PRESS_RIGHT])

        val writeKeyFn = driver.buildCommand(ProtocolAction.SetTouchMapping(TouchGesture.DOUBLE_LEFT, TouchAction.PLAY_PAUSE)).single()
        val parsedWrite = OpoPacketFramer().feed(writeKeyFn).single()
        assertEquals(OpoCommands.CMD_SET_KEY_FUNCTION, parsedWrite.cmd)
        assertEquals(
            listOf(0x02, 0x01, 0x01, 0x02, 0x01, 0x02, 0x01, 0x04, 0x08),
            parsedWrite.payload.map { it.toInt() and 0xFF },
        )

        // Status snapshot omitting Spatial Sound hides non-working Spatial Audio switch
        val statusNoSpatial = rxPacket(OpoCommands.RESP_STATUS, 0x0A, byteArrayOf(0x00, 0x01, 0x06, 0x01))
        assertTrue(driver.onBytesReceived(statusNoSpatial))
        assertTrue(driver.state.value.capabilities.hasLowLatency)
        assertFalse(driver.state.value.capabilities.hasSpatialAudio)
        assertFalse(driver.state.value.capabilities.hasWearDetection)
    }

    @Test
    fun `realme TechLife Buds T100 hides fake wear, spatial, and zero case while using realme EQ presets`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val spec = catalog.findModel("realme TechLife Buds T100")
        assertEquals("realme_techlife_buds_t100", spec?.id)
        val driver = OnePlusDriver("realme TechLife Buds T100", spec)


        // Real captured 0x8100 bitmap from T100: 00 8f 0c (keyFn=1, wear=0, find=0, anc=0, eq=1, customEq=0)
        assertTrue(driver.onBytesReceived(rxPacket(OpoCommands.RESP_HANDSHAKE, 0x01, byteArrayOf(0x00, 0x8F.toByte(), 0x0C))))
        driver.onBytesReceived(rxPacket(OpoCommands.RESP_PRODUCT_ID, 0x02, byteArrayOf(0x00, 0x20, 0x00, 0x06)))
        assertEquals("realme TechLife Buds T100", driver.state.value.modelName)
        assertFalse(driver.state.value.capabilities.hasAnc)
        assertFalse(driver.state.value.capabilities.hasCustomHardwareEq)
        assertFalse(driver.state.value.capabilities.hasFindMyBuds)
        assertFalse(driver.state.value.capabilities.hasSpatialAudio)
        assertFalse(driver.state.value.capabilities.hasWearDetection)
        assertEquals(
            listOf("Nature Balance", "Bass Boost+", "Clear Vocals", "Clear Bass"),
            driver.state.value.eqPresets.map { it.name },
        )

        // Real T100 battery: 03 01 5a 02 46 03 00 -> case 0x00 must stay null (N/A), not 0%
        val batReply = rxPacket(
            OpoCommands.RESP_BATTERY,
            0xF0,
            byteArrayOf(0x00, 0x03, 0x01, 0x5A, 0x02, 0x46, 0x03, 0x00),
        )
        assertTrue(driver.onBytesReceived(batReply))
        assertEquals(90, driver.state.value.battery.left.percent)
        assertEquals(70, driver.state.value.battery.right.percent)
        assertNull(driver.state.value.battery.case.percent)

        // Real T100 0x810D echoes 04 01 06 01 28 00 11 00 1b 00 1d 00; wear, dual, spatial, basswave remain hidden
        val statusReply = rxPacket(
            OpoCommands.RESP_STATUS,
            0x06,
            byteArrayOf(0x00, 0x06, 0x04, 0x01, 0x06, 0x01, 0x28, 0x00, 0x11, 0x00, 0x1B, 0x00, 0x1D, 0x00),
        )
        assertTrue(driver.onBytesReceived(statusReply))
        assertTrue(driver.state.value.capabilities.hasLowLatency)
        assertTrue(driver.state.value.lowLatency)
        assertFalse(driver.state.value.capabilities.hasWearDetection)
        assertFalse(driver.state.value.capabilities.hasDualConnection)
        assertFalse(driver.state.value.capabilities.hasSpatialAudio)
        assertFalse(driver.state.value.capabilities.hasBassWave)

        // Real T100 0x8108 table with 7 entries including 04 01 04 00; writing a single slot uses count=1 (realme Link parity)
        val keyFnReply = rxPacket(
            OpoCommands.RESP_KEY_FUNCTION,
            0x07,
            byteArrayOf(
                0x00, 0x07,
                0x01, 0x01, 0x02, 0x01,
                0x02, 0x01, 0x02, 0x01,
                0x01, 0x01, 0x03, 0x06,
                0x02, 0x01, 0x03, 0x06,
                0x01, 0x01, 0x04, 0x0C,
                0x02, 0x01, 0x04, 0x0B,
                0x04, 0x01, 0x04, 0x00,
            ),
        )
        assertTrue(driver.onBytesReceived(keyFnReply))
        val singleWrite = OpoPacketFramer().feed(
            driver.buildCommand(ProtocolAction.SetTouchMapping(TouchGesture.DOUBLE_LEFT, TouchAction.NEXT_TRACK)).single(),
        ).single()
        assertEquals(OpoCommands.CMD_SET_KEY_FUNCTION, singleWrite.cmd)
        assertEquals(
            listOf(0x01, 0x01, 0x01, 0x02, 0x06),
            singleWrite.payload.map { it.toInt() and 0xFF },
        )
    }

    @Test
    fun `OPOv1 supports BassWave, Dual Connection, spatial write rejection, and handshake timeout`() {
        val driver = OnePlusDriver("OnePlus Test Buds")


        // Feature push enables Dual Connection (0x11) and BassWave (0x1D), while BassWave level push parses -3
        assertTrue(
            driver.onBytesReceived(
                rxPacket(
                    OpoCommands.RESP_STATUS,
                    0x01,
                    byteArrayOf(0x00, 0x03, 0x11, 0x01, 0x1B, 0x00, 0x1D, 0x01),
                ),
            ),
        )
        assertTrue(driver.state.value.capabilities.hasDualConnection)
        assertTrue(driver.state.value.dualConnection)
        assertTrue(driver.state.value.capabilities.hasBassWave)
        assertTrue(driver.state.value.bassWaveEnabled)
        assertTrue(driver.state.value.capabilities.hasSpatialAudio)

        assertTrue(
            driver.onBytesReceived(
                rxPacket(
                    OpoCommands.RESP_BASSWAVE_LEVEL,
                    0x02,
                    byteArrayOf(0x00, 0xFB.toByte(), 0x05, (-3).toByte()),
                ),
            ),
        )
        assertEquals(-3, driver.state.value.bassWaveLevel)

        val bassCmd = OpoPacketFramer().feed(
            driver.buildCommand(ProtocolAction.SetBassWave(level = 4)).single(),
        ).single()
        assertEquals(OpoCommands.CMD_SET_BASSWAVE_LEVEL, bassCmd.cmd)
        assertEquals(listOf(0xFB, 0x05, 0x04), bassCmd.payload.map { it.toInt() and 0xFF })

        val dualCmd = OpoPacketFramer().feed(
            driver.buildCommand(ProtocolAction.SetDualConnection(false)).single(),
        ).single()
        assertEquals(OpoCommands.CMD_SET_FEATURE, dualCmd.cmd)
        assertEquals(listOf(OpoCommands.FEAT_DUAL_DEVICE, 0x00), dualCmd.payload.map { it.toInt() and 0xFF })

        // Enabling Spatial / Dual / BassWave followed by 00 readbacks hides unverified switches
        driver.buildCommand(ProtocolAction.SetSpatialAudio(true))
        driver.buildCommand(ProtocolAction.SetDualConnection(true))
        driver.buildCommand(ProtocolAction.SetBassWave(enabled = true))
        assertTrue(
            driver.onBytesReceived(
                rxPacket(
                    OpoCommands.RESP_STATUS,
                    0x03,
                    byteArrayOf(0x00, 0x03, 0x11, 0x00, 0x1B, 0x00, 0x1D, 0x00),
                ),
            ),
        )
        assertFalse(driver.state.value.capabilities.hasSpatialAudio)
        assertFalse(driver.state.value.capabilities.hasDualConnection)
        assertFalse(driver.state.value.capabilities.hasBassWave)

        // Noise Master Buds (BES ODM) routes to BOAT_BES rather than Bluetrum AB-Mate
        val catalog = DeviceCatalogParser.loadBundled()
        val masterMatch = catalog.findModel("Noise Master Buds")
        assertEquals(DriverFamily.BOAT_BES, masterMatch?.driverFamily)
        val masterFactory = ProtocolRegistry.resolve(
            DeviceFingerprint(
                name = "Noise Master Buds",
                address = "41:42:1A:00:00:01",
                sdpUuids = listOf("00001101-0000-1000-8000-00805F9B34FB"),
            ),
            masterMatch,
        )
        assertEquals(DriverFamily.BOAT_BES, masterFactory?.family)

        // Zero-RX timeout clears remaining unverified controls
        driver.onHandshakeTimeout()
        assertFalse(driver.state.value.capabilities.hasLowLatency)
        assertFalse(driver.state.value.capabilities.hasDualConnection)
        assertFalse(driver.state.value.capabilities.hasBassWave)
    }

    @Test
    fun `OpoPacketFramer parses seqless 0x04 frames and OnePlusDriver distinguishes 0x8109 wearing states`() {
        // Seqless frame: [AA, totalLen=11, slice=0x04, pad=0x00, cmdLo=0x09, cmdHi=0x81, lenLo=5, lenHi=0, payload...]
        val seqlessPayload = byteArrayOf(0x00, 0x02, 0x01, 0x01, 0x02, 0x03) // L=1(InBox), R=3(OutOfEar)
        val seqlessWire = byteArrayOf(
            0xAA.toByte(),
            (6 + seqlessPayload.size).toByte(),
            0x04,
            0x00,
            0x09,
            0x81.toByte(),
            seqlessPayload.size.toByte(),
            0x00,
        ) + seqlessPayload
        val msg = OpoPacketFramer().feed(seqlessWire).single()
        assertEquals(0x8109, msg.cmd)
        assertEquals(0, msg.seq)
        assertEquals(seqlessPayload.toList(), msg.payload.toList())

        val driver = OnePlusDriver("OPPO Enco Test")
        assertTrue(driver.onBytesReceived(seqlessWire))
        assertEquals(false, driver.state.value.leftWorn)
        assertEquals(false, driver.state.value.rightWorn)
        assertEquals(true, driver.state.value.battery.left.isInCase)
        assertEquals(false, driver.state.value.battery.right.isInCase)
    }

    @Test
    fun `SetSpatialAudio(false) hides toggle if bud readback stays stuck ON`() {
        val catalog = DeviceCatalogParser.loadBundled()
        val spec = catalog.findModel("OnePlus Bullets Wireless Z3")
        val driver = OnePlusDriver("OnePlus Bullets Wireless Z3", spec)

        // Bud initially reports Spatial ON (0x1B = 1)
        assertTrue(
            driver.onBytesReceived(
                rxPacket(
                    OpoCommands.RESP_STATUS,
                    0x01,
                    byteArrayOf(0x00, 0x01, OpoCommands.FEAT_SPATIAL_SOUND.toByte(), 0x01),
                ),
            ),
        )
        assertTrue(driver.state.value.capabilities.hasSpatialAudio)
        assertTrue(driver.state.value.spatialAudio)

        // User turns Spatial OFF, but firmware readback ignores write and reports 0x1B = 1
        val cmd = driver.buildCommand(ProtocolAction.SetSpatialAudio(false))
        assertEquals(1, cmd.size)
        assertTrue(
            driver.onBytesReceived(
                rxPacket(
                    OpoCommands.RESP_STATUS,
                    0x02,
                    byteArrayOf(0x00, 0x01, OpoCommands.FEAT_SPATIAL_SOUND.toByte(), 0x01),
                ),
            ),
        )
        assertFalse(driver.state.value.spatialAudio)
        assertFalse(driver.state.value.capabilities.hasSpatialAudio)
    }

    private fun rxPacket(cmd: Int, seq: Int, payload: ByteArray): ByteArray {
        val totalLen = 7 + payload.size
        return byteArrayOf(
            0xAA.toByte(),
            totalLen.toByte(),
            0x00,
            0x00,
            (cmd and 0xFF).toByte(),
            ((cmd ushr 8) and 0xFF).toByte(),
            seq.toByte(),
            (payload.size and 0xFF).toByte(),
            ((payload.size ushr 8) and 0xFF).toByte(),
        ) + payload
    }
}
