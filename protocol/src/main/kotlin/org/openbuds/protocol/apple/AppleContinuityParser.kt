// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.apple

import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit

/**
 * Pure-Kotlin parser for Apple Continuity BLE Proximity Pairing advertisements
 * (Company ID 0x004C, message type 0x07).
 *
 * Works rootless on every Android device (read-only passive BLE scan) and reports
 * model ID, Left/Right/Case battery in 10% increments, and charging flags.
 * Protocol interoperability informed by GPL-3.0 open-source research (Earshot / PairFree).
 */
data class AppleContinuityAdvert(
    val modelId: Int,
    val leftPercent: Int?,
    val rightPercent: Int?,
    val casePercent: Int?,
    val leftCharging: Boolean,
    val rightCharging: Boolean,
    val caseCharging: Boolean,
) {
    val modelName: String? get() = AppleModelIds.name(modelId)
    val isHeadphones: Boolean get() = AppleModelIds.isHeadphones(modelId)

    fun toBatteryStatus(): BatteryStatus = if (isHeadphones) {
        val pct = leftPercent ?: rightPercent
        val chg = if (leftPercent != null) leftCharging else rightCharging
        BatteryStatus(single = BatteryUnit(pct, chg))
    } else {
        BatteryStatus(
            left = BatteryUnit(leftPercent, leftCharging),
            right = BatteryUnit(rightPercent, rightCharging),
            case = BatteryUnit(casePercent, caseCharging),
        )
    }

    companion object {
        const val APPLE_COMPANY_ID = 0x004C
        const val TYPE_PROXIMITY_PAIRING = 0x07

        fun parse(manufacturerData: ByteArray?): AppleContinuityAdvert? {
            if (manufacturerData == null || manufacturerData.size < 8) return null
            if ((manufacturerData[0].toInt() and 0xFF) != TYPE_PROXIMITY_PAIRING) return null

            val model = ((manufacturerData[3].toInt() and 0xFF) shl 8) or (manufacturerData[4].toInt() and 0xFF)
            val status = manufacturerData[5].toInt() and 0xFF
            val flipped = (status and 0x20) == 0
            val battByte = manufacturerData[6].toInt() and 0xFF
            val hi = battByte ushr 4
            val lo = battByte and 0x0F
            val chgCaseByte = manufacturerData[7].toInt() and 0xFF
            val charge = chgCaseByte ushr 4
            val caseNib = chgCaseByte and 0x0F

            return AppleContinuityAdvert(
                modelId = model,
                leftPercent = decodeNibble(if (flipped) hi else lo),
                rightPercent = decodeNibble(if (flipped) lo else hi),
                casePercent = decodeNibble(caseNib),
                leftCharging = (charge and (if (flipped) 0x02 else 0x01)) != 0,
                rightCharging = (charge and (if (flipped) 0x01 else 0x02)) != 0,
                caseCharging = (charge and 0x04) != 0,
            )
        }

        private fun decodeNibble(nibble: Int): Int? = if (nibble in 0..10) nibble * 10 else null
    }
}

object AppleModelIds {
    private val NAMES = mapOf(
        0x0220 to "AirPods (1st gen)",
        0x0F20 to "AirPods (2nd gen)",
        0x1320 to "AirPods (3rd gen)",
        0x1920 to "AirPods 4",
        0x1B20 to "AirPods 4 (ANC)",
        0x0E20 to "AirPods Pro",
        0x1420 to "AirPods Pro 2",
        0x2420 to "AirPods Pro 2 (USB-C)",
        0x2720 to "AirPods Pro 3",
        0x0A20 to "AirPods Max",
        0x1F20 to "AirPods Max (USB-C)",
        0x0320 to "Powerbeats3",
        0x0B20 to "Powerbeats Pro",
        0x0D20 to "Powerbeats4",
        0x0520 to "BeatsX",
        0x0620 to "Beats Solo3",
        0x0920 to "Beats Studio3",
        0x0C20 to "Beats Solo Pro",
        0x1020 to "Beats Flex",
        0x1120 to "Beats Studio Buds",
        0x1220 to "Beats Fit Pro",
        0x1620 to "Beats Studio Buds+",
        0x1720 to "Beats Studio Pro",
    )

    private val HEADPHONES = setOf(0x0A20, 0x1F20, 0x0620, 0x0920, 0x0C20, 0x1720)

    fun name(modelId: Int): String? = NAMES[modelId]
    fun isHeadphones(modelId: Int): Boolean = modelId in HEADPHONES

    fun fitsName(modelId: Int, bluetoothName: String?): Boolean {
        val n = bluetoothName?.lowercase() ?: return true
        val modelName = name(modelId)?.lowercase() ?: return true
        if (("beats" in n) != ("beats" in modelName)) return false
        if (("max" in n) != ("max" in modelName)) return false
        if ("airpods" in n && ("pro" in n) != ("pro" in modelName)) return false
        return true
    }
}
