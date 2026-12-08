// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.nothing

/**
 * Nothing / CMF RFCOMM wire frame:
 * `55 | control (2B LE) | command (2B LE) | length (2B LE) | fsn (1B) | payload | crc16-MODBUS (2B LE)`
 *
 * Based on clean-room protocol documentation and PairFree's Nothing protocol specification.
 */
data class NothingFrame(
    val command: Int,
    val payload: ByteArray = ByteArray(0),
    val control: Int = CONTROL_SENT,
    val fsn: Int = 0,
) {
    val responseCode: Int get() = control and RESPONSE_CODE_MASK
    val ok: Boolean get() = responseCode == 0
    val hasCrc: Boolean get() = (control and CRC_BIT) != 0
    val isEvent: Boolean get() = (command and REQUEST_BIT) != 0
    val originalCommand: Int get() = command or REQUEST_BIT

    fun bytes(): ByteArray {
        require(payload.size <= MAX_PAYLOAD) { "Payload exceeds Nothing max: ${payload.size}" }
        val head = ByteArray(HEADER_SIZE + payload.size)
        head[0] = START_BYTE.toByte()
        head[1] = control.toByte()
        head[2] = (control ushr 8).toByte()
        head[3] = command.toByte()
        head[4] = (command ushr 8).toByte()
        head[5] = payload.size.toByte()
        head[6] = (payload.size ushr 8).toByte()
        head[7] = fsn.toByte()
        payload.copyInto(head, HEADER_SIZE)
        if (!hasCrc) return head
        val crc = crc16Modbus(head)
        return head + byteArrayOf(crc.toByte(), (crc ushr 8).toByte())
    }

    override fun equals(other: Any?): Boolean =
        other is NothingFrame &&
            command == other.command &&
            control == other.control &&
            fsn == other.fsn &&
            payload.contentEquals(other.payload)

    override fun hashCode(): Int {
        var result = command
        result = 31 * result + control
        result = 31 * result + fsn
        result = 31 * result + payload.contentHashCode()
        return result
    }

    companion object {
        const val START_BYTE = 0x55
        const val HEADER_SIZE = 8
        const val CRC_SIZE = 2
        const val CONTROL_SENT = 0x0160
        const val RESPONSE_CODE_MASK = 0x1F
        const val CRC_BIT = 0x20
        const val REQUEST_BIT = 0x8000
        const val MAX_PAYLOAD = 0x0800

        /** CRC-16/MODBUS: reflected polynomial 0xA001, initial value 0xFFFF ("123456789" -> 0x4B37). */
        fun crc16Modbus(bytes: ByteArray, from: Int = 0, to: Int = bytes.size): Int {
            var crc = 0xFFFF
            for (i in from until to) {
                crc = crc xor (bytes[i].toInt() and 0xFF)
                repeat(8) {
                    crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
                }
            }
            return crc
        }
    }
}

/** Stream reassembler for fragmented or coalesced Nothing/CMF RFCOMM reads. */
class NothingParser {
    private var buffer = ByteArray(0)

    fun feed(bytes: ByteArray): List<NothingFrame> {
        buffer += bytes
        val frames = mutableListOf<NothingFrame>()
        while (true) {
            val start = buffer.indexOf(NothingFrame.START_BYTE.toByte())
            if (start < 0) {
                buffer = ByteArray(0)
                break
            }
            if (start > 0) buffer = buffer.copyOfRange(start, buffer.size)
            if (buffer.size < NothingFrame.HEADER_SIZE) break

            val control = u16Le(1)
            val command = u16Le(3)
            val length = u16Le(5)
            if (length > NothingFrame.MAX_PAYLOAD) {
                buffer = buffer.copyOfRange(1, buffer.size)
                continue
            }
            val hasCrc = (control and NothingFrame.CRC_BIT) != 0
            val total = NothingFrame.HEADER_SIZE + length + if (hasCrc) NothingFrame.CRC_SIZE else 0
            if (buffer.size < total) break

            if (hasCrc) {
                val expectedCrc = u16Le(total - 2)
                val actualCrc = NothingFrame.crc16Modbus(buffer, 0, total - 2)
                if (expectedCrc != actualCrc) {
                    buffer = buffer.copyOfRange(1, buffer.size)
                    continue
                }
            }

            val fsn = buffer[7].toInt() and 0xFF
            val payload = buffer.copyOfRange(NothingFrame.HEADER_SIZE, NothingFrame.HEADER_SIZE + length)
            frames += NothingFrame(command = command, payload = payload, control = control, fsn = fsn)
            buffer = buffer.copyOfRange(total, buffer.size)
        }
        return frames
    }

    private fun u16Le(offset: Int): Int =
        (buffer[offset].toInt() and 0xFF) or ((buffer[offset + 1].toInt() and 0xFF) shl 8)
}
