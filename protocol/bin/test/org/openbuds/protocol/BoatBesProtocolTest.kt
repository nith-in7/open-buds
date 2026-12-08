// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.boat

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openbuds.protocol.AncSubMode
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.TouchAction
import org.openbuds.protocol.TouchGesture

class BoatBesProtocolTest {
    private val hostSeed = ByteArray(16) { (it + 1).toByte() }
    private val budSeed = ByteArray(42) { (0x20 + it).toByte() }

    private fun handshakeAndGetKey(driver: BoatBesDriver, expectedInitQueries: Int = 6): ByteArray {
        val connectFrames = driver.onConnect()
        assertEquals(1, connectFrames.size)

        // Buds reply with 02 10 <len16> <16> <budSeed> wrapped in HEAD..TAIL
        val budHelloPayload = ByteArray(5 + budSeed.size).apply {
            this[0] = BesTotaFrame.HANDSHAKE_BUD_RANDOM
            this[1] = BesTotaFrame.HANDSHAKE_REQ_HIGH
            this[2] = (budSeed.size + 1).toByte()
            this[3] = 0x00
            this[4] = budSeed.size.toByte()
            budSeed.copyInto(this, 5)
        }
        driver.onBytesReceived(BesTotaFrame.wrapWireFrame(budHelloPayload))

        val pendingConfirm = driver.drainPendingTx()
        assertEquals(1, pendingConfirm.size)
        val unwrappedConfirm = BesTotaFrame.StreamExtractor().feed(pendingConfirm.first()).single()
        val (expectedHash, expectedKey) = BesTotaFrame.deriveHashAndAesKey(budSeed, hostSeed)
        assertArrayEquals(BesTotaFrame.buildHashConfirm(expectedHash), unwrappedConfirm)

        // Buds acknowledge with 00 10 ... "suc"
        val ackPayload = ByteArray(15).apply {
            this[0] = BesTotaFrame.HANDSHAKE_RESULT
            this[1] = BesTotaFrame.HANDSHAKE_REQ_HIGH
            this[12] = 's'.code.toByte()
            this[13] = 'u'.code.toByte()
            this[14] = 'c'.code.toByte()
        }
        driver.onBytesReceived(BesTotaFrame.wrapWireFrame(ackPayload))

        val initQueries = driver.drainPendingTx()
        assertEquals(expectedInitQueries, initQueries.size)
        return expectedKey
    }

    private fun encryptBudResponse(key: ByteArray, cmd: Byte, vararg args: Byte): ByteArray {
        val inner = ByteArray(11 + args.size).apply {
            // TOTA v2 4-byte prefix + 0x08 0x63 hdr + cmd at [4+6=10]
            this[4] = 0x08
            this[5] = 0x63
            this[10] = cmd
            args.copyInto(this, 11)
        }
        return BesTotaFrame.wrapWireFrame(Aes128Cbc.encryptZeroPadded(key, inner))
    }

    @Test
    fun `completes BES TOTA v2 key agreement and decodes battery, wear, spatial, and touch map`() {
        val driver = BoatBesDriver("Airdopes Supreme") { hostSeed }
        val aesKey = handshakeAndGetKey(driver)

        // Fragmented stream with leading 0x9F byte + L/R/Case battery responses (1=Left, 2=Right, 3=Case)
        val leftBatt = encryptBudResponse(aesKey, 0x04, 0x01, 90)
        val rightBatt = encryptBudResponse(aesKey, 0x04, 0x02, 85)
        val caseBatt = encryptBudResponse(aesKey, 0x04, 0x03, 60)
        val combined = byteArrayOf(0x9F.toByte()) + leftBatt + rightBatt + byteArrayOf(0x9F.toByte()) + caseBatt
        assertFalse(driver.onBytesReceived(combined.copyOfRange(0, 17)))
        assertTrue(driver.onBytesReceived(combined.copyOfRange(17, combined.size)))

        assertEquals(90, driver.state.value.battery.left.percent)
        assertEquals(85, driver.state.value.battery.right.percent)
        assertEquals(60, driver.state.value.battery.case.percent)

        // In-Ear Detection + live L/R worn sensor push events (1=Left, 2=Right)
        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x07, 0x00, 0x01, 0x00, 0x01, 0x00)))
        assertTrue(driver.state.value.wearDetection)
        assertEquals(false, driver.state.value.leftWorn)
        assertEquals(false, driver.state.value.rightWorn)

        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x07, 0x01, 0x01, 0x01)))
        assertTrue(driver.state.value.wearDetection)
        assertEquals(true, driver.state.value.leftWorn)
        assertEquals(false, driver.state.value.rightWorn)

        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x07, 0x02, 0x01, 0x01)))
        assertEquals(true, driver.state.value.leftWorn)
        assertEquals(true, driver.state.value.rightWorn)

        // Spatial Audio
        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x15, 0x01)))
        assertTrue(driver.state.value.spatialAudio)
        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x15, 0x02)))
        assertFalse(driver.state.value.spatialAudio)

        // Touch mapping table (direct action codes confirmed against live capture)
        val touchResp = encryptBudResponse(
            aesKey,
            0x10,
            1, 0x0A, // SINGLE_LEFT -> PLAY_PAUSE
            2, 0x0A, // SINGLE_RIGHT -> PLAY_PAUSE
            3, 0x01, // DOUBLE_LEFT -> PREV_TRACK
            4, 0x02, // DOUBLE_RIGHT -> NEXT_TRACK
            7, 0x0C, // LONG_PRESS_LEFT -> SPATIAL_AUDIO
            8, 0x0B, // LONG_PRESS_RIGHT -> LOW_LATENCY
        )
        assertTrue(driver.onBytesReceived(touchResp))
        val map = driver.state.value.touchMappings
        assertEquals(TouchAction.PLAY_PAUSE, map[TouchGesture.SINGLE_LEFT])
        assertEquals(TouchAction.PLAY_PAUSE, map[TouchGesture.SINGLE_RIGHT])
        assertEquals(TouchAction.PREV_TRACK, map[TouchGesture.DOUBLE_LEFT])
        assertEquals(TouchAction.NEXT_TRACK, map[TouchGesture.DOUBLE_RIGHT])
        assertEquals(TouchAction.SPATIAL_AUDIO, map[TouchGesture.LONG_PRESS_LEFT])
        assertEquals(TouchAction.LOW_LATENCY, map[TouchGesture.LONG_PRESS_RIGHT])
    }

    @Test
    fun `encodes encrypted spatial audio, wear detect, and touch customization commands`() {
        val driver = BoatBesDriver("Airdopes Supreme") { hostSeed }
        val aesKey = handshakeAndGetKey(driver)

        val spatialCmd = driver.buildCommand(ProtocolAction.SetSpatialAudio(true)).single()
        val spatialDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(spatialCmd).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x03, 0x00, 0x15, 0x02, 0x01), spatialDec.copyOfRange(0, 7))

        val wearCmd = driver.buildCommand(ProtocolAction.SetWearDetection(false)).single()
        val wearDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(wearCmd).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x03, 0x00, 0x07, 0x00, 0x00), wearDec.copyOfRange(0, 7))

        val touchCmd = driver.buildCommand(
            ProtocolAction.SetTouchMapping(TouchGesture.DOUBLE_RIGHT, TouchAction.NEXT_TRACK),
        ).single()
        val touchDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(touchCmd).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x04, 0x00, 0x01, 0x02, 0x02, 0x02), touchDec.copyOfRange(0, 8))

        val readBacks = driver.buildReadBack(
            ProtocolAction.SetTouchMapping(TouchGesture.DOUBLE_RIGHT, TouchAction.NEXT_TRACK),
        )
        assertEquals(1, readBacks.size)
        val rbDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(readBacks.single()).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x01, 0x00, 0x10), rbDec.copyOfRange(0, 5))
    }

    @Test
    fun `supports ANC, Beast Mode, and 7-band hardware EQ on ANC BES catalog models`() {
        val primeSpec = BoatCatalogParser.loadBundled().findModel("Airdopes Prime 700 ANC")!!
        val driver = BoatBesDriver("Airdopes Prime 700 ANC", modelSpec = primeSpec) { hostSeed }
        // 3 batt + ANC + Beast + Wear + Spatial + Touch = 8 initial queries
        val aesKey = handshakeAndGetKey(driver, expectedInitQueries = 8)

        assertTrue(driver.state.value.capabilities.hasAnc)
        assertTrue(driver.state.value.capabilities.hasLowLatency)
        assertTrue(driver.state.value.capabilities.hasHardwareEq)
        assertEquals(listOf(60, 120, 250, 750, 2000, 5000, 15000), driver.state.value.customEqBands.map { it.freqHz })

        // ANC TX: LOW -> 0x05, TRANSPARENCY -> 0x02, OFF -> 0x04
        val ancLowCmd = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.ANC, AncSubMode.LOW)).single()
        val ancLowDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(ancLowCmd).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x03, 0x00, 0x12, 0x02, 0x05), ancLowDec.copyOfRange(0, 7))

        val ambCmd = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.TRANSPARENCY)).single()
        val ambDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(ambCmd).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x03, 0x00, 0x12, 0x02, 0x02), ambDec.copyOfRange(0, 7))

        val offCmd = driver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.OFF)).single()
        val offDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(offCmd).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x03, 0x00, 0x12, 0x02, 0x04), offDec.copyOfRange(0, 7))

        // ANC RX: 0x07 -> ANC HIGH, 0x04 -> OFF
        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x12, 0x07)))
        assertEquals(NoiseMode.ANC, driver.state.value.noiseMode)
        assertEquals(AncSubMode.HIGH, driver.state.value.ancSubMode)

        // Beast / Low Latency TX & RX (cmd 0x1A)
        val beastCmd = driver.buildCommand(ProtocolAction.SetLowLatency(true)).single()
        val beastDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(beastCmd).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x03, 0x00, 0x1A, 0x00, 0x01), beastDec.copyOfRange(0, 7))
        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x1A, 0x01)))
        assertTrue(driver.state.value.lowLatency)

        // 7-band BES EQ TX: [-5..+5 dB] shifted by +5 => [0..10]
        val eqCmd = driver.buildCommand(
            ProtocolAction.SetCustomEq(listOf(-5f, -2f, 0f, 1f, 3f, 4f, 5f)),
        ).single()
        val eqDec = Aes128Cbc.decrypt(aesKey, BesTotaFrame.StreamExtractor().feed(eqCmd).single())!!
        assertArrayEquals(
            byteArrayOf(0x08, 0x63, 0x09, 0x00, 0x13, 0x04, 0, 3, 5, 6, 8, 9, 10),
            eqDec.copyOfRange(0, 13),
        )
        assertTrue(driver.onBytesReceived(encryptBudResponse(aesKey, 0x13, 0x04, 1, 2, 5, 6, 7, 8, 9)))
        assertEquals(listOf(-4f, -3f, 0f, 1f, 2f, 3f, 4f), driver.state.value.customEqBands.map { it.gainDb })

        // Nirvana Zenith Pro uses 0x03 for ANC OFF per Lh80.O()
        val zenithSpec = BoatCatalogParser.loadBundled().findModel("Nirvana Zenith Pro")!!
        val zenithDriver = BoatBesDriver("Nirvana Zenith Pro", modelSpec = zenithSpec) { hostSeed }
        val zenithKey = handshakeAndGetKey(zenithDriver, expectedInitQueries = 8)
        val zOff = zenithDriver.buildCommand(ProtocolAction.SetNoiseMode(NoiseMode.OFF)).single()
        val zDec = Aes128Cbc.decrypt(zenithKey, BesTotaFrame.StreamExtractor().feed(zOff).single())!!
        assertArrayEquals(byteArrayOf(0x08, 0x63, 0x03, 0x00, 0x12, 0x02, 0x03), zDec.copyOfRange(0, 7))
    }
}
