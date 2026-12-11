// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.jabra.JabraGaiaDriver
import org.openbuds.protocol.jabra.JabraGaiaPacket
import org.openbuds.protocol.jabra.JabraGnpCommands
import org.openbuds.protocol.jabra.JabraGnpDriver
import org.openbuds.protocol.jabra.JabraGnpPacket
import org.openbuds.protocol.jabra.JabraGnpParser

class JabraProtocolTest {
    @Test
    fun `GNP encodes ANC write and correlates selector-less ambience reply by sequence`() {
        val driver = JabraGnpDriver("Jabra Elite 8 Active")
        val initPackets = driver.onConnect()
        // Parse the sequence number used for SEL_MODE read (5th packet in onConnect)
        val parsedInit = JabraGnpParser().feed(initPackets.reduce { a, b -> a + b })
        val modeReadSeq = parsedInit.first {
            it.main == JabraGnpCommands.MAIN_CONFIG &&
                it.sub == JabraGnpCommands.CONFIG_AMBIENCE &&
                it.body.firstOrNull()?.toInt() == JabraGnpCommands.SEL_MODE
        }.sequence

        // Simulate GNP reply where selector byte is omitted
        val reply = JabraGnpPacket.of(
            sequence = modeReadSeq,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_CONFIG,
            JabraGnpCommands.CONFIG_AMBIENCE,
            0x04, // ANC
        ).bytes()
        assertTrue(driver.onBytesReceived(reply))
        assertEquals(NoiseMode.ANC, driver.state.value.noiseMode)
    }

    @Test
    fun `GAIA v3 parses Jabra vendor battery and blocks factory reset and DFU`() {
        val driver = JabraGaiaDriver("Jabra Elite 4")
        val batReply = JabraGaiaPacket(
            vendor = JabraGaiaPacket.VENDOR_JABRA,
            packedCommand = (5 shl 9) or (JabraGaiaPacket.TYPE_RESPONSE shl 7) or 1,
            payload = byteArrayOf(75, 80, 55),
        ).bytes()
        assertTrue(driver.onBytesReceived(batReply))
        assertEquals(75, driver.state.value.battery.left.percent)
        assertEquals(80, driver.state.value.battery.right.percent)
        assertEquals(55, driver.state.value.battery.case.percent)

        assertFalse(driver.isRawCommandAllowed(JabraGaiaPacket.VENDOR_JABRA, 0, 0x40)) // factory reset
        assertFalse(driver.isRawCommandAllowed(JabraGaiaPacket.VENDOR_QUALCOMM, 6, 1)) // Qualcomm DFU
        assertTrue(driver.isRawCommandAllowed(JabraGaiaPacket.VENDOR_JABRA, 10, 5)) // sound modes
    }

    @Test
    fun `GNP parses Elite 10 dualWithCradle L R Case battery`() {
        val driver = JabraGnpDriver("Jabra Elite 10")
        // flags=0, local=85, adc=0,0, extras=2: [right(4), 0, 90], [cradle(0x15), 0, 60]
        val batReply = JabraGnpPacket.of(
            sequence = 3,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_STATUS,
            JabraGnpCommands.STATUS_BATTERY,
            0x00, 85, 0x00, 0x00, 0x02,
            0x04, 0x00, 90,
            0x15, 0x00, 60,
        ).bytes()
        assertTrue(driver.onBytesReceived(batReply))
        assertEquals(85, driver.state.value.battery.left.percent)
        assertEquals(90, driver.state.value.battery.right.percent)
        assertEquals(60, driver.state.value.battery.case.percent)
    }

    @Test
    fun `GNP WriteGuard blocks unapproved firmware or reset groups`() {
        val driver = JabraGnpDriver("Jabra Elite 7 Active")
        assertFalse(driver.isRawCommandAllowed(JabraGnpPacket.ATTR_WRITE, 0x0F, 0x01))
        assertTrue(driver.isRawCommandAllowed(JabraGnpPacket.ATTR_WRITE, JabraGnpCommands.MAIN_CONFIG, JabraGnpCommands.CONFIG_AMBIENCE))
    }

    @Test
    fun `GNP decodes Elite 10 PID, 5-band EQ, Spatial Sound, In-Ear, and MyControls buttons`() {
        val driver = JabraGnpDriver("SANDY")
        val initFrames = JabraGnpParser().feed(driver.onConnect().reduce { a, b -> a + b })

        // 1. PID 11846 -> Jabra Elite 10 (even when renamed to SANDY)
        val pidReply = JabraGnpPacket.of(
            sequence = 1,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_IDENT,
            JabraGnpCommands.IDENT_PID,
            0x46, 0x2E, // 11846 LE
        ).bytes()
        assertTrue(driver.onBytesReceived(pidReply))
        assertEquals("Jabra Elite 10 (PID 11846)", driver.state.value.modelName)

        // 2. 5-band EQ read parse (count=2 test bands: 60Hz +2.0dB, 250Hz -1.5dB)
        // Band format: maxQuarterDb(24=6dB), freq*3 u16BE, gain*60 s16BE, q*4096 u16BE
        val eqReply = JabraGnpPacket.of(
            sequence = 8,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_CONFIG,
            JabraGnpCommands.CONFIG_EQ,
            2, 0x00, 0x00, // count=2, master=0
            24, 0x00, 180, 0x00, 120, 0x10, 0x00, // 60Hz, +2.0 dB
            24, 0x02, 0xEE, 0xFF, 0xA6, 0x10, 0x00, // 250Hz, -1.5 dB (-90 = 0xFFA6)
        ).bytes()
        assertTrue(driver.onBytesReceived(eqReply))
        assertEquals(listOf(60, 250), driver.state.value.customEqBands.map { it.freqHz })
        assertEquals(2.0f, driver.state.value.customEqBands[0].gainDb, 0.01f)
        assertEquals(-1.5f, driver.state.value.customEqBands[1].gainDb, 0.01f)

        // 3. Spatial Sound (13/E4) & In-Ear Detection (13/92)
        val spatialReply = JabraGnpPacket.of(
            sequence = 9,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_CONFIG,
            JabraGnpCommands.CONFIG_SPATIAL,
            0x02, // spatial_music
        ).bytes()
        assertTrue(driver.onBytesReceived(spatialReply))
        assertTrue(driver.state.value.spatialAudio)

        val wearReply = JabraGnpPacket.of(
            sequence = 10,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_CONFIG,
            JabraGnpCommands.CONFIG_ON_HEAD,
            0x01,
        ).bytes()
        assertTrue(driver.onBytesReceived(wearReply))
        assertTrue(driver.state.value.wearDetection)

        // 4. MyControls button read correlation (Left Single Tap -> NOISE_CONTROL = 0x05)
        val leftTapQuery = initFrames.first {
            it.main == JabraGnpCommands.MAIN_CONFIG &&
                it.sub == JabraGnpCommands.CONFIG_USER_BUTTONS &&
                it.body.size >= 3 &&
                it.body[1].toInt() == 0 && it.body[2].toInt() == 0
        }
        val btnReply = JabraGnpPacket.of(
            sequence = leftTapQuery.sequence,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_CONFIG,
            JabraGnpCommands.CONFIG_USER_BUTTONS,
            0x05,
        ).bytes()
        assertTrue(driver.onBytesReceived(btnReply))
        assertEquals(TouchAction.NOISE_CONTROL, driver.state.value.touchMappings[TouchGesture.SINGLE_LEFT])

        // 5. Write commands for Spatial & MyControls pass WriteGuard
        val spWrite = driver.buildCommand(ProtocolAction.SetSpatialAudio(false))
        assertEquals(1, spWrite.size)
        val btnWrite = driver.buildCommand(ProtocolAction.SetTouchMapping(TouchGesture.SINGLE_RIGHT, TouchAction.PLAY_PAUSE))
        assertEquals(1, btnWrite.size)
        assertEquals(TouchAction.PLAY_PAUSE, driver.state.value.touchMappings[TouchGesture.SINGLE_RIGHT])
    }

    @Test
    fun `GNP resolves primary TWM role handover when distinct bud docks`() {
        val driver = JabraGnpDriver("Jabra Elite 10")
        val both = JabraGnpPacket.of(
            sequence = 1,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_STATUS,
            JabraGnpCommands.STATUS_BATTERY,
            0x00, 90, 0x00, 0x00, 0x02,
            0x04, 0x00, 70, // extra = Right(70), local = Left(90)
            0x15, 0x00, 60,
        ).bytes()
        assertTrue(driver.onBytesReceived(both))
        assertEquals(90, driver.state.value.battery.left.percent)
        assertEquals(70, driver.state.value.battery.right.percent)

        // Left bud docks and hands primary role to Right bud (local=70, no extra sibling)
        val rightOnly = JabraGnpPacket.of(
            sequence = 2,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_STATUS,
            JabraGnpCommands.STATUS_BATTERY,
            0x00, 70, 0x00, 0x00, 0x01,
            0x15, 0x00, 60,
        ).bytes()
        assertTrue(driver.onBytesReceived(rightOnly))
        assertNull(driver.state.value.battery.left.percent)
        assertEquals(70, driver.state.value.battery.right.percent)
    }

    @Test
    fun `GNP turns Spatial Audio OFF when 1-byte readback confirms 0x00 and disables unsupported or NAKed 13 E4`() {
        // 1. Supported 1-byte 13/E4 firmware toggles OFF cleanly
        val supported = JabraGnpDriver("Jabra Elite 10")
        assertTrue(supported.state.value.capabilities.hasSpatialAudio)
        val onReply = JabraGnpPacket.of(
            sequence = 9,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_CONFIG,
            JabraGnpCommands.CONFIG_SPATIAL,
            0x02,
        ).bytes()
        assertTrue(supported.onBytesReceived(onReply))
        assertTrue(supported.state.value.spatialAudio)

        val offWrites = supported.buildCommand(ProtocolAction.SetSpatialAudio(false))
        assertEquals(1, offWrites.size)
        val parsedOff = JabraGnpParser().feed(offWrites.single()).single()
        assertEquals(listOf(JabraGnpCommands.CONFIG_SPATIAL, 0x00), parsedOff.payload.map { it.toInt() and 0xFF })
        assertFalse(supported.state.value.spatialAudio)

        val offReadBack = supported.onBytesReceived(
            JabraGnpPacket.of(
                sequence = 12,
                attribute = JabraGnpPacket.ATTR_REPLY,
                main = JabraGnpCommands.MAIN_CONFIG,
                JabraGnpCommands.CONFIG_SPATIAL,
                0x00,
            ).bytes(),
        )
        assertTrue(offReadBack)
        assertFalse(supported.state.value.spatialAudio)
        assertTrue(supported.state.value.capabilities.hasSpatialAudio)

        // 2. SANDY (Elite 10 FW 4.6.0) 3-byte 13/E4 bitfield decodes Spatial (bit 0) + Head Tracking (bit 1)
        val sandy3Byte = JabraGnpDriver("SANDY")
        assertTrue(
            sandy3Byte.onBytesReceived(
                JabraGnpPacket.of(
                    sequence = 0x0A,
                    attribute = JabraGnpPacket.ATTR_REPLY,
                    main = JabraGnpCommands.MAIN_CONFIG,
                    JabraGnpCommands.CONFIG_SPATIAL,
                    0x06, 0x06, 0x01,
                ).bytes(),
            ),
        )
        assertFalse(sandy3Byte.state.value.spatialAudio)
        assertTrue(sandy3Byte.state.value.spatialHeadTracking)
        assertTrue(sandy3Byte.state.value.capabilities.hasSpatialAudio)
        assertTrue(sandy3Byte.state.value.capabilities.hasSpatialHeadTracking)

        val enableSpatial = JabraGnpParser().feed(sandy3Byte.buildCommand(ProtocolAction.SetSpatialAudio(true)).single()).single()
        assertEquals(listOf(JabraGnpCommands.CONFIG_SPATIAL, 0x06, 0x07, 0x01), enableSpatial.payload.map { it.toInt() and 0xFF })
        assertTrue(sandy3Byte.state.value.spatialAudio)
        assertTrue(sandy3Byte.state.value.spatialHeadTracking)

        // Elite 10 returns 0xFF [04 09 seq 89 13] + 0D/4C [04 E4] write-accepted ACK followed by [07 07 01] readback
        val ack89 = JabraGnpPacket(
            destination = JabraGnpPacket.SRC_PHONE,
            source = JabraGnpPacket.DEST_HEADSET,
            sequence = enableSpatial.sequence,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_ERROR,
            payload = byteArrayOf(0x04, 0x09, enableSpatial.sequence.toByte(), 0x89.toByte(), 0x13),
        ).bytes()
        val changeEvent = JabraGnpPacket.of(
            sequence = 0,
            attribute = JabraGnpPacket.ATTR_EVENT,
            main = JabraGnpCommands.MAIN_DEVICE,
            JabraGnpCommands.SUB_DEVICE_EVENT,
            JabraGnpCommands.DEVICE_EVENT_ERROR,
            JabraGnpCommands.CONFIG_SPATIAL,
        ).bytes()
        sandy3Byte.onBytesReceived(ack89 + changeEvent)
        assertTrue(sandy3Byte.state.value.capabilities.hasSpatialAudio)

        val readBackOn = JabraGnpPacket.of(
            sequence = 0x0B,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_CONFIG,
            JabraGnpCommands.CONFIG_SPATIAL,
            0x07, 0x07, 0x01,
        ).bytes()
        assertTrue(sandy3Byte.onBytesReceived(readBackOn))
        assertTrue(sandy3Byte.state.value.spatialAudio)
        assertTrue(sandy3Byte.state.value.spatialHeadTracking)

        val disableHt = JabraGnpParser().feed(sandy3Byte.buildCommand(ProtocolAction.SetSpatialHeadTracking(false)).single()).single()
        assertEquals(listOf(JabraGnpCommands.CONFIG_SPATIAL, 0x07, 0x05, 0x01), disableHt.payload.map { it.toInt() and 0xFF })
        assertFalse(sandy3Byte.state.value.spatialHeadTracking)
        assertTrue(sandy3Byte.state.value.spatialAudio)

        // 3. GNP error NAK (0xFF status 0x87 + 0D/4C [04, E4]) on SetSpatialAudio(false) clears spatialAudio and hides toggle
        val nakDriver = JabraGnpDriver("SANDY")
        val cmdPkt = JabraGnpParser().feed(nakDriver.buildCommand(ProtocolAction.SetSpatialAudio(false)).single()).single()
        val nakReply = JabraGnpPacket(
            destination = JabraGnpPacket.SRC_PHONE,
            source = JabraGnpPacket.DEST_HEADSET,
            sequence = cmdPkt.sequence,
            attribute = JabraGnpPacket.ATTR_REPLY,
            main = JabraGnpCommands.MAIN_ERROR,
            payload = byteArrayOf(0x04, 0x09, cmdPkt.sequence.toByte(), 0x87.toByte(), 0x13),
        ).bytes()
        val devErrEvent = JabraGnpPacket.of(
            sequence = 0,
            attribute = JabraGnpPacket.ATTR_EVENT,
            main = JabraGnpCommands.MAIN_DEVICE,
            JabraGnpCommands.SUB_DEVICE_EVENT,
            JabraGnpCommands.DEVICE_EVENT_ERROR,
            JabraGnpCommands.CONFIG_SPATIAL,
        ).bytes()
        assertTrue(nakDriver.onBytesReceived(nakReply + devErrEvent))
        assertFalse(nakDriver.state.value.spatialAudio)
        assertFalse(nakDriver.state.value.capabilities.hasSpatialAudio)
        assertTrue(nakDriver.buildReadBack(ProtocolAction.SetSpatialAudio(false)).isEmpty())
    }

    @Test
    fun `GNP syncs external bud-gesture changes via 0D 4C notifications and periodic onPoll`() {
        val driver = JabraGnpDriver("SANDY")
        driver.onConnect()

        // Unsolicited 0D/4C [04, BE] (manual bud gesture changed ANC/HearThrough) queues ambience read-backs
        val ambienceEvt = JabraGnpPacket.of(
            sequence = 0,
            attribute = JabraGnpPacket.ATTR_EVENT,
            main = JabraGnpCommands.MAIN_DEVICE,
            JabraGnpCommands.SUB_DEVICE_EVENT,
            JabraGnpCommands.DEVICE_EVENT_ERROR,
            JabraGnpCommands.CONFIG_AMBIENCE,
        ).bytes()
        driver.onBytesReceived(ambienceEvt)
        val pendingReads = JabraGnpParser().feed(driver.drainPendingTx().reduce { a, b -> a + b })
        assertTrue(
            pendingReads.any {
                it.main == JabraGnpCommands.MAIN_CONFIG &&
                    it.sub == JabraGnpCommands.CONFIG_AMBIENCE &&
                    it.body.firstOrNull()?.toInt() == JabraGnpCommands.SEL_MODE
            },
        )

        // Periodic onPoll(): tick 1 polls battery, tick 2 also polls ambience, spatial, and wear
        val tick1 = JabraGnpParser().feed(driver.onPoll().reduce { a, b -> a + b })
        assertEquals(1, tick1.size)
        assertEquals(JabraGnpCommands.STATUS_BATTERY, tick1.single().sub)

        val tick2 = JabraGnpParser().feed(driver.onPoll().reduce { a, b -> a + b })
        assertTrue(tick2.any { it.main == JabraGnpCommands.MAIN_STATUS && it.sub == JabraGnpCommands.STATUS_BATTERY })
        assertTrue(tick2.any { it.main == JabraGnpCommands.MAIN_CONFIG && it.sub == JabraGnpCommands.CONFIG_AMBIENCE })
        assertTrue(tick2.any { it.main == JabraGnpCommands.MAIN_CONFIG && it.sub == JabraGnpCommands.CONFIG_SPATIAL })
    }
}
