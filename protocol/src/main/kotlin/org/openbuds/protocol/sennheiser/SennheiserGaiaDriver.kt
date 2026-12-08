// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.sennheiser

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudDriver
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.WriteGuard
import org.openbuds.protocol.catalog.ModelSpec
import org.openbuds.protocol.jabra.JabraGaiaPacket
import org.openbuds.protocol.jabra.JabraGaiaParser

/**
 * Pure-Kotlin Sennheiser GAIA v3 RFCOMM driver (vendor 0x0495) for Momentum 4 / TW3 / TW4 / Accentum.
 * Protocol interoperability informed by GPL-3.0 open-source research (Earshot / momentum4-control).
 */
object SennheiserCommands {
    const val VENDOR = 0x0495

    const val ON_HEAD_SET = 0x0400
    const val ON_HEAD_GET = 0x0401
    const val BATTERY_GET = 0x0603
    const val FIRMWARE_GET = 0x1201
    const val MODEL_ID_GET = 0x1206
    const val TH_SET = 0x1804
    const val TH_GET = 0x1805
    const val ANC_SET = 0x1A04
    const val ANC_GET = 0x1A05

    val ALLOWED = setOf(
        ON_HEAD_SET,
        ON_HEAD_GET,
        BATTERY_GET,
        FIRMWARE_GET,
        MODEL_ID_GET,
        TH_SET,
        TH_GET,
        ANC_SET,
        ANC_GET,
    )
    val writeGuard = WriteGuard<Int> { it in ALLOWED }

    fun build(cmdId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        if (!writeGuard.isAllowed(cmdId)) {
            throw SecurityException("Blocked disallowed Sennheiser GAIA cmd 0x${cmdId.toString(16)}")
        }
        return JabraGaiaPacket(VENDOR, cmdId, payload).bytes()
    }
}

class SennheiserGaiaDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "Sennheiser GAIA v3"

    private val ioLock = Any()
    private val parser = JabraGaiaParser(allowedVendors = setOf(SennheiserCommands.VENDOR))
    private var ancEnabled = false
    private var thEnabled = false
    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "Sennheiser",
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            formFactor = catalogMatch?.ui?.formFactor
                ?: if (deviceName.contains("TW", ignoreCase = true) || deviceName.contains("True Wireless", ignoreCase = true)) {
                    UiFormFactor.TWS_COMPACT
                } else {
                    UiFormFactor.OVER_EAR
                },
            accentHex = catalogMatch?.ui?.accentHex ?: "#0096D6",
            capabilities = DeviceCapabilities(
                hasAnc = catalogMatch?.hasFeature("anc") ?: true,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: true,
                hasWearDetection = catalogMatch?.hasFeature("in_ear") ?: true,
                hasFindMyBuds = false,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = listOf(
        SennheiserCommands.build(SennheiserCommands.MODEL_ID_GET),
        SennheiserCommands.build(SennheiserCommands.FIRMWARE_GET),
        SennheiserCommands.build(SennheiserCommands.BATTERY_GET),
        SennheiserCommands.build(SennheiserCommands.ANC_GET),
        SennheiserCommands.build(SennheiserCommands.TH_GET),
        SennheiserCommands.build(SennheiserCommands.ON_HEAD_GET),
    )

    override fun onPoll(): List<ByteArray> = listOf(
        SennheiserCommands.build(SennheiserCommands.BATTERY_GET),
    )

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (pkt in parser.feed(bytes)) {
            if (!pkt.isReply && !pkt.isNotification) continue
            if (pkt.vendor != SennheiserCommands.VENDOR) continue
            val baseCmd = pkt.packedCommand and 0xFE7F
            val p = pkt.payload
            when (baseCmd) {
                SennheiserCommands.MODEL_ID_GET -> {
                    val model = p.decodeToString().trim('\u0000', ' ')
                    if (model.isNotBlank()) _state.update { it.copy(modelName = model) }
                }
                SennheiserCommands.FIRMWARE_GET -> {
                    if (p.size >= 6) {
                        val maj = ((p[0].toInt() and 0xFF) shl 8) or (p[1].toInt() and 0xFF)
                        val min = ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)
                        val pat = ((p[4].toInt() and 0xFF) shl 8) or (p[5].toInt() and 0xFF)
                        _state.update { it.copy(firmware = "$maj.$min.$pat") }
                    }
                }
                SennheiserCommands.BATTERY_GET -> {
                    when (p.size) {
                        1 -> {
                            val pct = (p[0].toInt() and 0xFF).takeIf { it in 0..100 }
                            _state.update { it.copy(battery = BatteryStatus(single = BatteryUnit(pct))) }
                        }
                        2, 3 -> {
                            val l = (p[0].toInt() and 0xFF).takeIf { it in 0..100 }
                            val r = (p[1].toInt() and 0xFF).takeIf { it in 0..100 }
                            val c = p.getOrNull(2)?.let { (it.toInt() and 0xFF).takeIf { v -> v in 0..100 } }
                            _state.update {
                                it.copy(
                                    battery = BatteryStatus(
                                        left = BatteryUnit(l),
                                        right = BatteryUnit(r),
                                        case = BatteryUnit(c),
                                    ),
                                )
                            }
                        }
                    }
                }
                SennheiserCommands.ANC_GET, SennheiserCommands.ANC_SET -> {
                    if (p.isNotEmpty()) {
                        ancEnabled = (p[0].toInt() and 0xFF) != 0
                        updateNoiseModeFromFlags()
                    }
                }
                SennheiserCommands.TH_GET, SennheiserCommands.TH_SET -> {
                    if (p.isNotEmpty()) {
                        thEnabled = (p[0].toInt() and 0xFF) != 0
                        updateNoiseModeFromFlags()
                    }
                }
                SennheiserCommands.ON_HEAD_GET, SennheiserCommands.ON_HEAD_SET -> {
                    if (p.isNotEmpty()) {
                        _state.update { it.copy(wearDetection = (p[0].toInt() and 0xFF) != 0) }
                    }
                }
            }
        }
        _state.value != before
    }

    private fun updateNoiseModeFromFlags() {
        val mode = when {
            thEnabled -> NoiseMode.TRANSPARENCY
            ancEnabled -> NoiseMode.ANC
            else -> NoiseMode.OFF
        }
        _state.update { it.copy(noiseMode = mode) }
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            _state.update { it.copy(noiseMode = action.mode) }
            when (action.mode) {
                NoiseMode.ANC -> listOf(
                    SennheiserCommands.build(SennheiserCommands.TH_SET, byteArrayOf(0x00)),
                    SennheiserCommands.build(SennheiserCommands.ANC_SET, byteArrayOf(0x01)),
                )
                NoiseMode.TRANSPARENCY -> listOf(
                    SennheiserCommands.build(SennheiserCommands.TH_SET, byteArrayOf(0x01)),
                )
                NoiseMode.OFF -> listOf(
                    SennheiserCommands.build(SennheiserCommands.TH_SET, byteArrayOf(0x00)),
                    SennheiserCommands.build(SennheiserCommands.ANC_SET, byteArrayOf(0x00)),
                )
            }
        }
        is ProtocolAction.SetWearDetection -> {
            _state.update { it.copy(wearDetection = action.enabled) }
            listOf(SennheiserCommands.build(SennheiserCommands.ON_HEAD_SET, byteArrayOf(if (action.enabled) 1 else 0)))
        }
        ProtocolAction.RefreshBattery, ProtocolAction.RefreshAll -> onPoll()
        else -> emptyList()
    }
}
