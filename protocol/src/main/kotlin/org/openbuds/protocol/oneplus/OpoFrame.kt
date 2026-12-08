// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.oneplus

import org.openbuds.protocol.WriteGuard
import java.io.ByteArrayOutputStream

/**
 * Pure-Kotlin framing and allow-listed command builder for the OnePlus / OPPO / realme
 * HeyMelody RFCOMM protocol (OPOv1).
 *
 * Frame layout:
 *   [0xAA] [TotalLen (LEB128)] [slice (0x00 whole, 1/2/3 multi-slice)] [0x00]
 *   [cmdLo, cmdHi (u16 LE)] [seq (u8)] [payLenLo, payLenHi (u16 LE)] [payload...]
 *
 * Protocol interoperability details informed by GPL-3.0 open-source research (QuickBuds).
 */
data class OpoMessage(
    val cmd: Int,
    val seq: Int,
    val payload: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is OpoMessage && cmd == other.cmd && seq == other.seq && payload.contentEquals(other.payload)

    override fun hashCode(): Int = (cmd * 31 + seq) * 31 + payload.contentHashCode()
}

object OpoCommands {
    const val START_BYTE: Byte = 0xAA.toByte()

    // Queries
    const val CMD_HANDSHAKE = 0x0100
    const val CMD_QUERY_PRODUCT_ID = 0x0103
    const val CMD_QUERY_FIRMWARE = 0x0105
    const val CMD_QUERY_BATTERY = 0x0106
    const val CMD_QUERY_KEY_FUNCTION = 0x0108
    const val CMD_QUERY_WEARING = 0x0109
    const val CMD_QUERY_ANC = 0x010C
    const val CMD_QUERY_STATUS = 0x010D
    const val CMD_QUERY_EQ = 0x010F
    const val CMD_QUERY_EQ_ALL = 0x0122
    const val CMD_QUERY_BASSWAVE_LEVEL = 0x0124
    const val CMD_QUERY_SPATIAL_TYPE = 0x012A

    // Replies (CMD | 0x8000)
    const val RESP_HANDSHAKE = 0x8100
    const val RESP_PRODUCT_ID = 0x8103
    const val RESP_FIRMWARE = 0x8105
    const val RESP_BATTERY = 0x8106
    const val RESP_KEY_FUNCTION = 0x8108
    const val RESP_WEARING = 0x8109
    const val RESP_ANC = 0x810C
    const val RESP_STATUS = 0x810D
    const val RESP_EQ = 0x810F
    const val RESP_EQ_ALL = 0x8122
    const val RESP_BASSWAVE_LEVEL = 0x8124
    const val RESP_SPATIAL_TYPE = 0x812A
    const val RESP_SAVE_CUSTOM_EQ = 0x8418

    // Event subscription & spontaneous pushes
    const val CMD_QUERY_BROADCAST = 0x0200
    const val CMD_ACTIVE_REPORT = 0x0204
    const val CMD_REGISTER_NOTIFY = 0x0205
    const val CMD_FEATURE_PUSH = 0x0503
    const val CMD_EQ_CHANGED = 0x0504
    const val CMD_SPATIAL_TYPE_PUSH = 0x0510

    const val EVT_BATTERY = 0x01
    const val EVT_WEARING = 0x02
    const val EVT_ANC = 0x03
    const val EVT_GAME_MODE = 0x05

    // Safe feature writes (strictly allow-listed; zero OTA/DFU/reset opcodes)
    const val CMD_FIND_BUDS = 0x0400
    const val CMD_SET_KEY_FUNCTION = 0x0401
    const val CMD_SET_FEATURE = 0x0403
    const val CMD_SET_ANC = 0x0404
    const val CMD_SET_EQ = 0x0406
    const val CMD_SAVE_CUSTOM_EQ = 0x0418
    const val CMD_SET_BASSWAVE_LEVEL = 0x041B
    const val CMD_SET_SPATIAL_TYPE = 0x0422

    // 0x0403 / 0x010D feature switch IDs
    const val FEAT_AUTO_PLAY_PAUSE = 0x04
    const val FEAT_GAME_MODE = 0x06
    const val FEAT_GOLDEN_SOUND = 0x0B
    const val FEAT_DUAL_DEVICE = 0x11
    const val FEAT_HIRES_CODEC = 0x18
    const val FEAT_SPATIAL_SOUND = 0x1B
    const val FEAT_BASSWAVE = 0x1D
    const val FEAT_GAME_SOUND = 0x27
    const val FEAT_GAME_MODE_MAIN = 0x28

    // Strict allow-list for WriteGuard — never permits OTA, DFU, or factory reset.
    val ALLOWED_COMMANDS = setOf(
        CMD_HANDSHAKE,
        CMD_QUERY_PRODUCT_ID,
        CMD_QUERY_FIRMWARE,
        CMD_QUERY_BATTERY,
        CMD_QUERY_KEY_FUNCTION,
        CMD_QUERY_WEARING,
        CMD_QUERY_ANC,
        CMD_QUERY_STATUS,
        CMD_QUERY_EQ,
        CMD_QUERY_EQ_ALL,
        CMD_QUERY_BASSWAVE_LEVEL,
        CMD_QUERY_SPATIAL_TYPE,
        CMD_QUERY_BROADCAST,
        CMD_REGISTER_NOTIFY,
        CMD_FIND_BUDS,
        CMD_SET_KEY_FUNCTION,
        CMD_SET_FEATURE,
        CMD_SET_ANC,
        CMD_SET_EQ,
        CMD_SAVE_CUSTOM_EQ,
        CMD_SET_BASSWAVE_LEVEL,
        CMD_SET_SPATIAL_TYPE,
    )

    val PRODUCT_ID_TO_MODEL = mapOf(
        "050414" to "OnePlus Bullets Wireless Z2",
        "050C14" to "OnePlus Bullets Wireless Z2 ANC",
        "051014" to "OnePlus Bullets Wireless Z3",
        "061414" to "OnePlus Nord Buds",
        "061C14" to "OnePlus Nord Buds CE",
        "062414" to "OnePlus Nord Buds 2",
        "062C14" to "OnePlus Nord Buds 2r",
        "063C14" to "OnePlus Buds 3",
        "064014" to "OnePlus Buds Pro 3",
        "064414" to "OnePlus Nord Buds 3 Pro",
        "065414" to "OnePlus Buds 4",
        "066814" to "OnePlus Nord Buds 4 Pro",
        "067014" to "OnePlus Nord Buds 4",
        "067814" to "OnePlus Buds Pro 4",
        "060020" to "realme TechLife Buds T100",
        "061412" to "realme TechLife Buds T100",
        "062812" to "realme Buds T110",
        "066012" to "realme TechLife Buds",
        "067852" to "realme TechLife Buds T500 Pro",
        "050410" to "OPPO Enco M31",
        "050810" to "OPPO Enco M32",
        "050C10" to "OPPO Enco M33",
        "050412" to "realme Buds Wireless 2S",
        "050812" to "realme Buds Wireless 3",
        "050C12" to "realme Buds Wireless 3 Neo",
    )

    val writeGuard = WriteGuard<Int> { cmd -> cmd in ALLOWED_COMMANDS }

    fun buildPacket(cmd: Int, seq: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        if (!writeGuard.isAllowed(cmd)) {
            throw SecurityException("Blocked disallowed OPO command 0x${cmd.toString(16)}")
        }
        val payLen = payload.size
        var totalLen = 7 + payLen
        val out = ByteArrayOutputStream(10 + payLen)
        out.write(START_BYTE.toInt() and 0xFF)
        do {
            val b = totalLen and 0x7F
            totalLen = totalLen ushr 7
            out.write(if (totalLen != 0) b or 0x80 else b)
        } while (totalLen != 0)
        out.write(0x00) // slice = whole frame
        out.write(0x00)
        out.write(cmd and 0xFF)
        out.write((cmd ushr 8) and 0xFF)
        out.write(seq and 0xFF)
        out.write(payLen and 0xFF)
        out.write((payLen ushr 8) and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }
}

/**
 * Stateful stream framer for 0xAA-delimited OPOv1 packets with LEB128 length and multi-slice reassembly.
 */
class OpoPacketFramer {
    private var pending = ByteArray(0)
    private var slices: ByteArray? = null

    fun feed(chunk: ByteArray): List<OpoMessage> {
        if (chunk.isEmpty()) return emptyList()
        pending += chunk
        val out = mutableListOf<OpoMessage>()

        while (pending.isNotEmpty()) {
            val start = pending.indexOf(OpoCommands.START_BYTE)
            if (start < 0) {
                pending = ByteArray(0)
                break
            }
            if (start > 0) {
                pending = pending.copyOfRange(start, pending.size)
            }
            val lenInfo = readLeb128(pending)
            if (lenInfo == null) {
                if (pending.size > 4) {
                    pending = pending.copyOfRange(1, pending.size)
                    continue
                }
                break
            }
            val (totalLen, lenBytes) = lenInfo
            if (pending.size < 2 + lenBytes) break

            val slice = pending[1 + lenBytes].toInt() and 0xFF
            val seqless = (slice and 0x04) != 0
            val sliced = !seqless && (slice in 1..3)
            val minTotalLen = when {
                sliced -> 4
                seqless -> 6
                else -> 7
            }
            val frameLen = 1 + lenBytes + totalLen
            if (totalLen < minTotalLen || frameLen > 2048) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            if (pending.size < frameLen) break

            val frame = pending.copyOfRange(0, frameLen)
            pending = pending.copyOfRange(frameLen, pending.size)

            val body = if (sliced) {
                val sliceData = frame.copyOfRange(1 + lenBytes + 3, frameLen)
                joinSlice(slice, sliceData)
            } else {
                frame.copyOfRange(1 + lenBytes + 2, frameLen)
            }
            if (body != null) {
                if (seqless && body.size >= 4) {
                    val cmd = (body[0].toInt() and 0xFF) or ((body[1].toInt() and 0xFF) shl 8)
                    val payLen = (body[2].toInt() and 0xFF) or ((body[3].toInt() and 0xFF) shl 8)
                    if (body.size - 4 >= payLen) {
                        out += OpoMessage(cmd, 0, body.copyOfRange(4, 4 + payLen))
                    }
                } else if (!seqless && body.size >= 5) {
                    val cmd = (body[0].toInt() and 0xFF) or ((body[1].toInt() and 0xFF) shl 8)
                    val seq = body[2].toInt() and 0xFF
                    val payLen = (body[3].toInt() and 0xFF) or ((body[4].toInt() and 0xFF) shl 8)
                    if (body.size - 5 >= payLen) {
                        out += OpoMessage(cmd, seq, body.copyOfRange(5, 5 + payLen))
                    }
                }
            }
        }
        return out
    }

    private fun joinSlice(slice: Int, data: ByteArray): ByteArray? {
        if (slice == 1) {
            if (data.size > MAX_REASSEMBLED_BYTES) {
                slices = null
                return null
            }
            slices = data
            return null
        }
        val prev = slices ?: return null
        if (prev.size + data.size > MAX_REASSEMBLED_BYTES) {
            slices = null
            return null
        }
        val joined = prev + data
        if (slice != 3) {
            slices = joined
            return null
        }
        slices = null
        return joined
    }

    companion object {
        private const val MAX_REASSEMBLED_BYTES = 4096
    }

    private fun readLeb128(buf: ByteArray): Pair<Int, Int>? {
        var result = 0
        var shift = 0
        var i = 1
        while (i < buf.size && i <= 3) {
            val b = buf[i].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) {
                return result to i
            }
            shift += 7
            i++
        }
        return null
    }
}
