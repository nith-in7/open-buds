// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.jabra

/**
 * Jabra Sound+ GNP packet over RFCOMM SPP (`00001101-...`, fallback ch 3):
 * `[destination=4][source=9][sequence][(attribute << 6) | totalLength][main][payload...]`
 * Total length includes the 5-byte header and is at most 63 bytes.
 */
data class JabraGnpPacket(
    val destination: Int,
    val source: Int,
    val sequence: Int,
    val attribute: Int,
    val main: Int,
    val payload: ByteArray,
) {
    init {
        require(attribute in 0..3) { "Invalid GNP attribute: $attribute" }
        require(HEADER_SIZE + payload.size <= MAX_LENGTH) { "GNP packet exceeds 63 bytes: ${HEADER_SIZE + payload.size}" }
    }

    val sub: Int? get() = payload.firstOrNull()?.toInt()?.and(0xFF)
    val body: ByteArray get() = if (payload.isEmpty()) payload else payload.copyOfRange(1, payload.size)

    fun bytes(): ByteArray {
        val total = HEADER_SIZE + payload.size
        val out = ByteArray(total)
        out[0] = destination.toByte()
        out[1] = source.toByte()
        out[2] = sequence.toByte()
        out[3] = ((attribute shl 6) or total).toByte()
        out[4] = main.toByte()
        payload.copyInto(out, HEADER_SIZE)
        return out
    }

    override fun equals(other: Any?): Boolean =
        other is JabraGnpPacket &&
            destination == other.destination &&
            source == other.source &&
            sequence == other.sequence &&
            attribute == other.attribute &&
            main == other.main &&
            payload.contentEquals(other.payload)

    override fun hashCode(): Int {
        var result = destination
        result = 31 * result + source
        result = 31 * result + sequence
        result = 31 * result + attribute
        result = 31 * result + main
        result = 31 * result + payload.contentHashCode()
        return result
    }

    companion object {
        const val ATTR_EVENT = 0
        const val ATTR_READ = 1
        const val ATTR_WRITE = 2
        const val ATTR_REPLY = 3

        const val DEST_HEADSET = 4
        const val SRC_PHONE = 9
        const val HEADER_SIZE = 5
        const val MAX_LENGTH = 63

        fun of(sequence: Int, attribute: Int, main: Int, vararg payload: Int): JabraGnpPacket =
            JabraGnpPacket(
                destination = DEST_HEADSET,
                source = SRC_PHONE,
                sequence = sequence and 0xFF,
                attribute = attribute,
                main = main,
                payload = ByteArray(payload.size) { payload[it].toByte() },
            )
    }
}

/** Stream reassembler for Jabra GNP RFCOMM frames. */
class JabraGnpParser {
    private var buffer = ByteArray(0)

    fun feed(bytes: ByteArray): List<JabraGnpPacket> {
        buffer += bytes
        val packets = mutableListOf<JabraGnpPacket>()
        while (buffer.size >= 4) {
            val total = buffer[3].toInt() and 0x3F
            if (total < JabraGnpPacket.HEADER_SIZE) {
                buffer = buffer.copyOfRange(1, buffer.size)
                continue
            }
            if (buffer.size < total) break
            packets += JabraGnpPacket(
                destination = buffer[0].toInt() and 0xFF,
                source = buffer[1].toInt() and 0xFF,
                sequence = buffer[2].toInt() and 0xFF,
                attribute = (buffer[3].toInt() and 0xFF) ushr 6,
                main = buffer[4].toInt() and 0xFF,
                payload = buffer.copyOfRange(JabraGnpPacket.HEADER_SIZE, total),
            )
            buffer = buffer.copyOfRange(total, buffer.size)
        }
        return packets
    }
}
