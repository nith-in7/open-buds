// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.jabra

/**
 * Qualcomm GAIA v3 packet used by Jabra Elite 2 / 3 / 4 / 5 / Connect 5t:
 * `FF 03 00 len vendor16BE cmd16BE payload...`
 */
data class JabraGaiaPacket(
    val vendor: Int,
    val packedCommand: Int,
    val payload: ByteArray = ByteArray(0),
) {
    val feature: Int get() = (packedCommand ushr 9) and 0x7F
    val type: Int get() = (packedCommand ushr 7) and 0x03
    val operation: Int get() = packedCommand and 0x7F

    val isCommand: Boolean get() = type == TYPE_COMMAND
    val isNotification: Boolean get() = type == TYPE_NOTIFICATION
    val isReply: Boolean get() = type == TYPE_RESPONSE
    val isError: Boolean get() = type == TYPE_ERROR

    fun bytes(): ByteArray {
        require(payload.size <= 254) { "GAIA v3 payload max 254 bytes: ${payload.size}" }
        val out = ByteArray(8 + payload.size)
        out[0] = SOF
        out[1] = VERSION_3
        out[2] = 0x00 // no checksum flag
        out[3] = payload.size.toByte()
        out[4] = (vendor ushr 8).toByte()
        out[5] = vendor.toByte()
        out[6] = (packedCommand ushr 8).toByte()
        out[7] = packedCommand.toByte()
        payload.copyInto(out, 8)
        return out
    }

    override fun equals(other: Any?): Boolean =
        other is JabraGaiaPacket &&
            vendor == other.vendor &&
            packedCommand == other.packedCommand &&
            payload.contentEquals(other.payload)

    override fun hashCode(): Int {
        var result = vendor
        result = 31 * result + packedCommand
        result = 31 * result + payload.contentHashCode()
        return result
    }

    companion object {
        const val SOF: Byte = 0xFF.toByte()
        const val VERSION_3: Byte = 0x03

        const val VENDOR_JABRA = 0x0067
        const val VENDOR_QUALCOMM = 0x001D

        const val TYPE_COMMAND = 0
        const val TYPE_NOTIFICATION = 1
        const val TYPE_RESPONSE = 2
        const val TYPE_ERROR = 3

        fun command(vendor: Int, feature: Int, operation: Int, payload: ByteArray = ByteArray(0)): JabraGaiaPacket =
            JabraGaiaPacket(vendor, (feature shl 9) or (TYPE_COMMAND shl 7) or operation, payload)
    }
}

/** Stream reassembler for GAIA v3 RFCOMM frames. */
class JabraGaiaParser(private val allowedVendors: Set<Int> = setOf(JabraGaiaPacket.VENDOR_JABRA, JabraGaiaPacket.VENDOR_QUALCOMM)) {
    private var buffer = ByteArray(0)

    fun feed(bytes: ByteArray): List<JabraGaiaPacket> {
        buffer += bytes
        val packets = mutableListOf<JabraGaiaPacket>()
        while (buffer.size >= 8) {
            val start = buffer.indexOf(JabraGaiaPacket.SOF)
            if (start < 0) {
                buffer = ByteArray(0)
                break
            }
            if (start > 0) buffer = buffer.copyOfRange(start, buffer.size)
            if (buffer.size < 8) break

            val ver = buffer[1].toInt() and 0xFF
            val flags = buffer[2].toInt() and 0xFF
            val len = buffer[3].toInt() and 0xFF
            val hasChecksum = (flags and 0x01) != 0
            val total = 8 + len + if (hasChecksum) 1 else 0
            if (ver != 3) {
                buffer = buffer.copyOfRange(1, buffer.size)
                continue
            }
            if (buffer.size < total) break

            val vendor = ((buffer[4].toInt() and 0xFF) shl 8) or (buffer[5].toInt() and 0xFF)
            val cmd = ((buffer[6].toInt() and 0xFF) shl 8) or (buffer[7].toInt() and 0xFF)
            if (vendor in allowedVendors) {
                packets += JabraGaiaPacket(vendor, cmd, buffer.copyOfRange(8, 8 + len))
            }
            buffer = buffer.copyOfRange(total, buffer.size)
        }
        return packets
    }
}
