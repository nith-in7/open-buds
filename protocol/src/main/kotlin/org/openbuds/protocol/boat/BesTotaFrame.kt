// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.boat

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32

/**
 * Low-level framing and key-agreement helpers for BES TOTA v2 over RFCOMM SPP
 * (`66666666-6666-6666-6666-666666666666`).
 *
 * Packet framing & AES key-agreement follow the open BES TOTA specification
 * (cf. PairFree `BesTota.kt`, GPL-3.0-or-later).
 */
object BesTotaFrame {
    val HEAD: ByteArray = byteArrayOf(0x48, 0x45, 0x41, 0x44) // "HEAD"
    val TAIL: ByteArray = byteArrayOf(0x54, 0x41, 0x49, 0x4C) // "TAIL"

    const val HANDSHAKE_REQ_HIGH: Byte = 0x10
    const val HANDSHAKE_HOST_RANDOM: Byte = 0x01
    const val HANDSHAKE_BUD_RANDOM: Byte = 0x02
    const val HANDSHAKE_HASH_CONFIRM: Byte = 0x03
    const val HANDSHAKE_RESULT: Byte = 0x00

    /** Wraps [payload] in `0x9F + frameLenLE(4) + HEAD + lenLE(4) + payload + crc32LE(4) + TAIL`. */
    fun wrapWireFrame(payload: ByteArray): ByteArray {
        val innerFrame = ByteArray(4 + 4 + payload.size + 4 + 4)
        HEAD.copyInto(innerFrame, 0)
        writeU32Le(innerFrame, 4, payload.size.toLong())
        payload.copyInto(innerFrame, 8)
        writeU32Le(innerFrame, 8 + payload.size, crc32(payload))
        TAIL.copyInto(innerFrame, 12 + payload.size)

        val out = ByteArray(1 + 4 + innerFrame.size)
        out[0] = 0x9F.toByte()
        writeU32Le(out, 1, innerFrame.size.toLong())
        innerFrame.copyInto(out, 5)
        return out
    }

    /** Encodes a `0x6308` TOTA inner command frame (`[0x08, 0x63, lenLo, lenHi, cmd, ...args]`). */
    fun encodeInnerCommand(cmd: Byte, payload: ByteArray? = null): ByteArray {
        val body = if (payload == null) {
            byteArrayOf(cmd)
        } else {
            ByteArray(1 + payload.size).also {
                it[0] = cmd
                payload.copyInto(it, 1)
            }
        }
        val frame = ByteArray(4 + body.size)
        frame[0] = 0x08
        frame[1] = 0x63
        frame[2] = (body.size and 0xFF).toByte()
        frame[3] = ((body.size ushr 8) and 0xFF).toByte()
        body.copyInto(frame, 4)
        return frame
    }

    /**
     * Decodes a decrypted TOTA v2 inner response into `(cmd, args)` (`pkt[6]` and `pkt[7..]`).
     * Supports both the 4-byte TOTA v2 prefix (`decrypted[4..5] == 08 63`) and direct `08 63` at offset 0.
     */
    fun decodeInnerResponse(decrypted: ByteArray): Pair<Int, ByteArray>? {
        val base = when {
            decrypted.size >= 11 && decrypted[4] == 0x08.toByte() && decrypted[5] == 0x63.toByte() -> 4
            decrypted.size >= 7 && decrypted[0] == 0x08.toByte() && decrypted[1] == 0x63.toByte() -> 0
            else -> return null
        }
        val innerLen = (decrypted[base + 2].toInt() and 0xFF) or ((decrypted[base + 3].toInt() and 0xFF) shl 8)
        val cmd = decrypted[base + 6].toInt() and 0xFF
        val lenEnd = if (innerLen in 3..(decrypted.size - (base + 4))) {
            base + 4 + innerLen
        } else {
            decrypted.size
        }
        val args = decrypted.copyOfRange(base + 7, maxOf(base + 7, lenEnd))
        return cmd to args
    }

    fun buildRandomRequest(hostSeed: ByteArray): ByteArray {
        require(hostSeed.size in 16..127) { "Host handshake seed must be 16..127 bytes" }
        val payloadLen = hostSeed.size + 1
        val out = ByteArray(4 + payloadLen)
        out[0] = HANDSHAKE_HOST_RANDOM
        out[1] = HANDSHAKE_REQ_HIGH
        out[2] = (payloadLen and 0xFF).toByte()
        out[3] = ((payloadLen ushr 8) and 0xFF).toByte()
        out[4] = hostSeed.size.toByte()
        hostSeed.copyInto(out, 5)
        return out
    }

    fun parseBudRandom(framePayload: ByteArray): ByteArray? {
        if (framePayload.size < 6) return null
        if (framePayload[0] != HANDSHAKE_BUD_RANDOM || framePayload[1] != HANDSHAKE_REQ_HIGH) return null
        val seedLen = framePayload[4].toInt() and 0xFF
        if (seedLen <= 0 || framePayload.size < 5 + seedLen) return null
        return framePayload.copyOfRange(5, 5 + seedLen)
    }

    fun deriveHashAndAesKey(budSeed: ByteArray, hostSeed: ByteArray): Pair<ByteArray, ByteArray> {
        val len = maxOf(budSeed.size, hostSeed.size)
        val mixed = ByteArray(len)
        for (i in 0 until len) {
            val b = if (i < budSeed.size) budSeed[i].toInt() and 0xFF else 0
            val h = if (i < hostSeed.size) hostSeed[i].toInt() and 0xFF else 0
            val m = when (i % 6) {
                0 -> b + h
                1 -> b * h
                2 -> b and h
                3 -> b or h
                4 -> b xor h
                else -> b * b + h * h
            }
            mixed[i] = (m and 0xFF).toByte()
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(mixed)
        val aesKey = ByteArray(16) { idx -> hash[idx * 2] }
        return hash to aesKey
    }

    fun buildHashConfirm(hash: ByteArray): ByteArray {
        require(hash.size == 32) { "SHA-256 hash must be 32 bytes" }
        val out = ByteArray(5 + 32)
        out[0] = HANDSHAKE_HASH_CONFIRM
        out[1] = HANDSHAKE_REQ_HIGH
        out[2] = 0x21
        out[3] = 0x00
        out[4] = 0x20
        hash.copyInto(out, 5)
        return out
    }

    fun isHandshakeSuccess(framePayload: ByteArray): Boolean {
        if (framePayload.size < 15) return false
        if (framePayload[0] != HANDSHAKE_RESULT || framePayload[1] != HANDSHAKE_REQ_HIGH) return false
        return framePayload[12] == 's'.code.toByte() &&
            framePayload[13] == 'u'.code.toByte() &&
            framePayload[14] == 'c'.code.toByte()
    }

    fun crc32(data: ByteArray): Long = CRC32().apply { update(data) }.value and 0xFFFF_FFFFL

    private fun writeU32Le(dst: ByteArray, offset: Int, value: Long) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    /**
     * Stateful RFCOMM stream deframer for `HEAD + lenLE + payload + crc32LE + TAIL` packets,
     * tolerating leading/inter-frame `0x9F` stream separator bytes and partial reads.
     */
    class StreamExtractor {
        private var buf = ByteArray(0)

        fun feed(chunk: ByteArray): List<ByteArray> {
            if (chunk.isNotEmpty()) {
                buf += chunk
            }
            val frames = mutableListOf<ByteArray>()
            while (true) {
                val headIdx = findHead(buf)
                if (headIdx < 0) {
                    // Preserve last 3 bytes in case "HEAD" spans chunks
                    if (buf.size > 3) buf = buf.copyOfRange(buf.size - 3, buf.size)
                    break
                }
                if (headIdx > 0) {
                    buf = buf.copyOfRange(headIdx, buf.size)
                }
                if (buf.size < 16) break // Minimum empty frame = HEAD(4) + len(4) + crc(4) + TAIL(4)
                val len = ByteBuffer.wrap(buf, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (len < 0 || len > 4096) {
                    // False "HEAD" match — skip 1 byte and resync
                    buf = buf.copyOfRange(1, buf.size)
                    continue
                }
                val totalLen = 16 + len
                if (buf.size < totalLen) break
                val tailValid = buf[8 + len + 4] == TAIL[0] &&
                    buf[8 + len + 5] == TAIL[1] &&
                    buf[8 + len + 6] == TAIL[2] &&
                    buf[8 + len + 7] == TAIL[3]
                if (!tailValid) {
                    buf = buf.copyOfRange(1, buf.size)
                    continue
                }
                val payload = buf.copyOfRange(8, 8 + len)
                val expectedCrc = ByteBuffer.wrap(buf, 8 + len, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFF_FFFFL
                if (crc32(payload) == expectedCrc) {
                    frames += payload
                }
                buf = buf.copyOfRange(totalLen, buf.size)
            }
            return frames
        }

        private fun findHead(data: ByteArray): Int {
            for (i in 0..(data.size - 4)) {
                if (data[i] == HEAD[0] &&
                    data[i + 1] == HEAD[1] &&
                    data[i + 2] == HEAD[2] &&
                    data[i + 3] == HEAD[3]
                ) {
                    return i
                }
            }
            return -1
        }
    }
}
