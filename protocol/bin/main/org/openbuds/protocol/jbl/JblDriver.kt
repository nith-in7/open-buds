// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.jbl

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

/**
 * Pure-Kotlin JBL Harman-AA (H-AA) driver over BLE GATT / RFCOMM.
 * Framing: 0xAA [cmd] [len (1B or 2B LE for 0x06/0xA2)] [payload].
 * Protocol interoperability informed by GPL-3.0 open-source research (Earshot / jbl-control).
 */
data class JblPacket(val command: Int, val payload: ByteArray)

object JblCommands {
    const val HEADER = 0xAA
    const val SERVICE_UUID = "65786365-6c70-6f69-6e74-2e636f6d0000"
    const val WRITE_CHAR_UUID = "65786365-6c70-6f69-6e74-2e636f6d0001"
    const val NOTIFY_CHAR_UUID = "65786365-6c70-6f69-6e74-2e636f6d0002"

    const val INFO = 0x06
    const val FIND = 0x23
    const val LISTENING = 0x91
    const val NOTIFY_ON = 0x9B

    const val MODE_SET = 0x10
    const val MODE_GET = 0x11
    const val MODE_STATUS = 0x12

    const val FID_FIRMWARE = 0x05
    const val FID_SPATIAL = 0x0C
    const val FID_BATTERY_HEADBAND = 0x19
    const val FID_BATTERY_LEFT = 0x1A
    const val FID_BATTERY_RIGHT = 0x1B
    const val FID_BATTERY_CASE = 0x1C

    val ALLOWED = setOf(INFO, FIND, LISTENING, NOTIFY_ON)
    val writeGuard = WriteGuard<Int> { it in ALLOWED }

    fun build(cmd: Int, payload: ByteArray = ByteArray(0), longLen: Boolean = cmd == INFO): ByteArray {
        if (!writeGuard.isAllowed(cmd)) {
            throw SecurityException("Blocked disallowed JBL H-AA command 0x${cmd.toString(16)}")
        }
        return if (longLen) {
            byteArrayOf(
                HEADER.toByte(),
                cmd.toByte(),
                (payload.size and 0xFF).toByte(),
                ((payload.size ushr 8) and 0xFF).toByte(),
            ) + payload
        } else {
            byteArrayOf(HEADER.toByte(), cmd.toByte(), payload.size.toByte()) + payload
        }
    }

    fun buildInfoRead(fids: List<Int>): ByteArray {
        val body = ByteArray(1 + fids.size * 2)
        body[0] = 0x01 // GET marker
        for ((i, fid) in fids.withIndex()) {
            body[1 + i * 2] = ((fid ushr 8) and 0xFF).toByte()
            body[2 + i * 2] = (fid and 0xFF).toByte()
        }
        return build(INFO, body, longLen = true)
    }
}

class JblFramer {
    private var buf = ByteArray(0)
    fun feed(chunk: ByteArray): List<JblPacket> {
        if (chunk.isEmpty()) return emptyList()
        buf = if (buf.size + chunk.size > MAX_RX_BUFFER) {
            chunk.takeLast(MAX_RX_BUFFER).toByteArray()
        } else {
            buf + chunk
        }
        val out = mutableListOf<JblPacket>()
        while (buf.size >= 3) {
            val start = buf.indexOf(JblCommands.HEADER.toByte())
            if (start < 0) {
                buf = ByteArray(0)
                break
            }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 3) break
            val cmd = buf[1].toInt() and 0xFF
            val isLong = cmd == JblCommands.INFO || cmd == 0xA2 || cmd == 0xA9
            val hdrSize = if (isLong) 4 else 3
            if (buf.size < hdrSize) break
            val len = if (isLong) {
                (buf[2].toInt() and 0xFF) or ((buf[3].toInt() and 0xFF) shl 8)
            } else {
                buf[2].toInt() and 0xFF
            }
            if (len > MAX_FRAME_PAYLOAD) {
                buf = buf.copyOfRange(1, buf.size)
                continue
            }
            if (buf.size < hdrSize + len) break
            out += JblPacket(cmd, buf.copyOfRange(hdrSize, hdrSize + len))
            buf = buf.copyOfRange(hdrSize + len, buf.size)
        }
        return out
    }

    companion object {
        private const val MAX_RX_BUFFER = 4096
        private const val MAX_FRAME_PAYLOAD = 1024
    }
}

class JblDriver(
    deviceName: String,
    catalogMatch: ModelSpec? = null,
) : EarbudDriver {

    override val driverName: String = "JBL Harman-AA (BLE)"

    private val ioLock = Any()
    private val framer = JblFramer()
    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = "JBL",
            modelName = catalogMatch?.modelName ?: deviceName,
            protocolName = driverName,
            formFactor = catalogMatch?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
            accentHex = catalogMatch?.ui?.accentHex ?: "#FF5500",
            capabilities = DeviceCapabilities(
                hasAnc = catalogMatch?.hasFeature("anc") ?: true,
                hasTransparency = catalogMatch?.hasFeature("ambient") ?: true,
                hasSpatialAudio = false,
                hasFindMyBuds = catalogMatch?.hasFeature("find_my_buds") ?: true,
            ),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = listOf(
        JblCommands.build(JblCommands.NOTIFY_ON, byteArrayOf(0x01)),
        JblCommands.buildInfoRead(
            listOf(
                JblCommands.FID_FIRMWARE,
                JblCommands.FID_SPATIAL,
                JblCommands.FID_BATTERY_LEFT,
                JblCommands.FID_BATTERY_RIGHT,
                JblCommands.FID_BATTERY_CASE,
                JblCommands.FID_BATTERY_HEADBAND,
            ),
        ),
        JblCommands.build(JblCommands.LISTENING, byteArrayOf(JblCommands.MODE_GET.toByte())),
    )

    override fun onPoll(): List<ByteArray> = listOf(
        JblCommands.buildInfoRead(
            listOf(
                JblCommands.FID_BATTERY_LEFT,
                JblCommands.FID_BATTERY_RIGHT,
                JblCommands.FID_BATTERY_CASE,
                JblCommands.FID_BATTERY_HEADBAND,
            ),
        ),
    )

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        val before = _state.value
        for (pkt in framer.feed(bytes)) {
            when (pkt.command) {
                JblCommands.INFO -> parseInfoTlv(pkt.payload)
                JblCommands.LISTENING -> parseListening(pkt.payload)
            }
        }
        _state.value != before
    }

    private fun parseInfoTlv(p: ByteArray) {
        if (p.size < 4 || (p[0].toInt() and 0xFF) != 0x02) return
        var i = 1
        while (i + 3 <= p.size) {
            val fid = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
            val len = p[i + 2].toInt() and 0xFF
            i += 3
            if (i + len > p.size) break
            val v = p.copyOfRange(i, i + len)
            i += len
            when (fid) {
                JblCommands.FID_FIRMWARE -> {
                    val fw = v.decodeToString().trim('\u0000', ' ')
                    if (fw.isNotBlank()) _state.update { it.copy(firmware = fw) }
                }
                JblCommands.FID_SPATIAL -> if (v.isNotEmpty()) {
                    _state.update { it.copy(spatialAudio = (v[0].toInt() and 0xFF) != 0) }
                }
                JblCommands.FID_BATTERY_HEADBAND -> if (v.isNotEmpty()) {
                    val raw = v[0].toInt() and 0xFF
                    val pct = (raw and 0x7F).takeIf { it in 0..100 }
                    val chg = pct != null && (raw and 0x80) != 0
                    _state.update { it.copy(battery = it.battery.copy(single = BatteryUnit(pct, chg))) }
                }
                JblCommands.FID_BATTERY_LEFT -> if (v.isNotEmpty()) {
                    val raw = v[0].toInt() and 0xFF
                    val pct = (raw and 0x7F).takeIf { it in 0..100 }
                    val chg = pct != null && (raw and 0x80) != 0
                    _state.update { it.copy(battery = it.battery.copy(left = BatteryUnit(pct, chg))) }
                }
                JblCommands.FID_BATTERY_RIGHT -> if (v.isNotEmpty()) {
                    val raw = v[0].toInt() and 0xFF
                    val pct = (raw and 0x7F).takeIf { it in 0..100 }
                    val chg = pct != null && (raw and 0x80) != 0
                    _state.update { it.copy(battery = it.battery.copy(right = BatteryUnit(pct, chg))) }
                }
                JblCommands.FID_BATTERY_CASE -> if (v.isNotEmpty()) {
                    val raw = v[0].toInt() and 0xFF
                    val pct = (raw and 0x7F).takeIf { it in 0..100 }
                    val chg = pct != null && (raw and 0x80) != 0
                    _state.update { it.copy(battery = it.battery.copy(case = BatteryUnit(pct, chg))) }
                }
            }
        }
    }

    private fun parseListening(p: ByteArray) {
        if (p.size < 3 || (p[0].toInt() and 0xFF) != JblCommands.MODE_STATUS) return
        var active = NoiseMode.OFF
        var i = 1
        while (i + 1 < p.size) {
            val mode = p[i].toInt() and 0xFF
            val on = (p[i + 1].toInt() and 0xFF) != 0
            if (on) {
                active = when (mode) {
                    1 -> NoiseMode.ANC
                    2, 3 -> NoiseMode.TRANSPARENCY
                    else -> NoiseMode.OFF
                }
            }
            i += 2
        }
        _state.update { it.copy(noiseMode = active) }
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        is ProtocolAction.SetNoiseMode -> {
            _state.update { it.copy(noiseMode = action.mode) }
            val payload = when (action.mode) {
                NoiseMode.ANC -> byteArrayOf(JblCommands.MODE_SET.toByte(), 0x01, 0x01)
                NoiseMode.TRANSPARENCY -> byteArrayOf(JblCommands.MODE_SET.toByte(), 0x02, 0x01)
                NoiseMode.OFF -> byteArrayOf(JblCommands.MODE_SET.toByte(), 0x01, 0x00, 0x02, 0x00, 0x03, 0x00)
            }
            listOf(JblCommands.build(JblCommands.LISTENING, payload))
        }
        is ProtocolAction.RingEarbuds -> {
            val on = if (action.left || action.right) 0x01 else 0x00
            listOf(JblCommands.build(JblCommands.FIND, byteArrayOf(on.toByte())))
        }
        ProtocolAction.RefreshBattery, ProtocolAction.RefreshAll -> onPoll()
        else -> emptyList()
    }
}
