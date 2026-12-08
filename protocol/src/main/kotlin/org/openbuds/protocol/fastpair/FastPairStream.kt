// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.fastpair

import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.BudPlacement

/**
 * Google Fast Pair Message Stream parser (`<group u8> <code u8> <len u16 BE> <data>`).
 * Adapted under GPL-3.0-or-later from QuickBuds (`FastPairStream.kt`).
 *
 * Strictly read-only: extracts L/R/Case battery updates (Group 0x03, Code 0x03) and
 * device information metadata (Group 0x03, Code 0x01 / 0x02) when streamed over RFCOMM.
 */
object FastPairStream {
    const val SERVICE_UUID = "df21fe2c-2515-4fdb-8886-f12c4d67927c"
    const val BLE_SERVICE_UUID = "0000fe2c-0000-1000-8000-00805f9b34fb"

    const val GROUP_DEVICE_INFO = 0x03
    const val CODE_MODEL_ID = 0x01
    const val CODE_BLE_ADDR = 0x02
    const val CODE_BATTERY_UPDATED = 0x03

    private const val BLE_FIELD_BATTERY_SHOW_UI = 0x03
    private const val BLE_FIELD_BATTERY_HIDE_UI = 0x04

    data class Message(val group: Int, val code: Int, val data: ByteArray)

    /** Splits complete packets from [buf] up to [size] and returns (messages, bytesConsumed). */
    fun split(buf: ByteArray, size: Int = buf.size): Pair<List<Message>, Int> {
        val limit = size.coerceIn(0, buf.size)
        val out = mutableListOf<Message>()
        var offset = 0
        while (limit - offset >= 4) {
            val len = ((buf[offset + 2].toInt() and 0xFF) shl 8) or (buf[offset + 3].toInt() and 0xFF)
            if (limit - offset - 4 < len) break
            out += Message(
                group = buf[offset].toInt() and 0xFF,
                code = buf[offset + 1].toInt() and 0xFF,
                data = buf.copyOfRange(offset + 4, offset + 4 + len),
            )
            offset += 4 + len
        }
        return out to offset
    }

    /** Decodes a single Fast Pair battery byte (`bit7 = charging`, `bits0..6 = 0..100` or `0x7F` unknown). */
    fun decodeBatteryUnit(raw: Byte): BatteryUnit {
        val unsigned = raw.toInt() and 0xFF
        val charging = (unsigned and 0x80) != 0
        val pct = unsigned and 0x7F
        val validPct = if (pct in 0..100) pct else null
        val placement = when {
            validPct != null && charging -> BudPlacement.IN_OPEN_CASE
            else -> BudPlacement.UNKNOWN
        }
        return BatteryUnit(
            percent = validPct,
            charging = charging,
            placement = placement,
        )
    }

    /** Extracts Left / Right / Case battery when [message] is Group 0x03, Code 0x03. */
    fun parseBattery(message: Message): BatteryStatus? {
        if (message.group != GROUP_DEVICE_INFO || message.code != CODE_BATTERY_UPDATED || message.data.size < 3) {
            return null
        }
        val left = decodeBatteryUnit(message.data[0])
        val right = decodeBatteryUnit(message.data[1])
        val case = decodeBatteryUnit(message.data[2])
        val singleFallback = listOfNotNull(left.percent, right.percent).minOrNull()
        val singleCharging = (left.percent != null && left.charging) || (right.percent != null && right.charging)
        return BatteryStatus(
            left = left,
            right = right,
            case = case,
            single = BatteryUnit(singleFallback, singleCharging),
        )
    }

    /** Extracts 3-byte Fast Pair Model ID string (Group 0x03, Code 0x01), e.g. `b30ff2`. */
    fun parseModelId(message: Message): String? {
        if (message.group != GROUP_DEVICE_INFO || message.code != CODE_MODEL_ID || message.data.size < 3) {
            return null
        }
        return message.data.take(3).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    /**
     * Parses Google Fast Pair Not-Discoverable BLE Service Data (`0xFE2C`) for embedded
     * L/R/Case Battery Data fields (type `0x03` show-UI or `0x04` hide-UI, length 3).
     */
    fun parseBleServiceData(serviceData: ByteArray): BatteryStatus? {
        // Discoverable advertisements are 3-byte Model IDs; not-discoverable ads have flags + TLVs.
        if (serviceData.size < 5) return null
        val version = (serviceData[0].toInt() and 0xF0) ushr 4
        if (version != 0) return null

        var offset = 1
        while (offset < serviceData.size) {
            val header = serviceData[offset].toInt() and 0xFF
            val fieldLen = (header ushr 4) and 0x0F
            val fieldType = header and 0x0F
            val valueStart = offset + 1
            val valueEnd = valueStart + fieldLen
            if (valueEnd > serviceData.size) break

            if ((fieldType == BLE_FIELD_BATTERY_SHOW_UI || fieldType == BLE_FIELD_BATTERY_HIDE_UI) && fieldLen == 3) {
                val left = decodeBatteryUnit(serviceData[valueStart])
                val right = decodeBatteryUnit(serviceData[valueStart + 1])
                val case = decodeBatteryUnit(serviceData[valueStart + 2])
                if (left.percent == null && right.percent == null && case.percent == null &&
                    !left.charging && !right.charging && !case.charging
                ) {
                    return null
                }
                val singleFallback = listOfNotNull(left.percent, right.percent).minOrNull()
                val singleCharging = (left.percent != null && left.charging) || (right.percent != null && right.charging)
                return BatteryStatus(
                    left = left,
                    right = right,
                    case = case,
                    single = BatteryUnit(singleFallback, singleCharging),
                )
            }
            offset = valueEnd
        }
        return null
    }
}
