// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.jieli

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.EarbudDriver
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.WriteGuard
import org.openbuds.protocol.catalog.ModelSpec

/**
 * BLE GATT driver plugin for JieLi RCSP (`0xAE00` / `0xAE01` / `0xAE02`) headsets.
 * Uses only allow-listed read-only `GET_TARGET_INFO` (`0x02`) and `GET_SYS_INFO` (`0x07`)
 * queries behind [WriteGuard] to read battery telemetry safely over GATT.
 */
class JieliRcspDriver(
    deviceName: String,
    modelSpec: ModelSpec? = null,
) : EarbudDriver {
    override val driverName: String = "JieLi RCSP (BLE GATT)"

    private val ioLock = Any()
    private val writeGuard = WriteGuard<Byte> { op -> op in ALLOWED_OPS }
    private var txSeq: Int = 1
    private var rxBuf = ByteArray(0)

    private val _state = MutableStateFlow(
        EarbudState(
            connected = true,
            deviceName = deviceName,
            brand = modelSpec?.brand ?: "boAt",
            modelName = modelSpec?.modelName ?: deviceName,
            protocolName = "JieLi RCSP (BLE 0xAE00)",
            formFactor = modelSpec?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
            accentHex = modelSpec?.ui?.accentHex,
            capabilities = DeviceCapabilities(hasFindMyBuds = false),
        ),
    )
    override val state: StateFlow<EarbudState> = _state.asStateFlow()

    override fun onConnect(): List<ByteArray> = listOfNotNull(
        encodeCommand(OP_GET_SYS_INFO, byteArrayOf(SYS_FUNCTION_COMMON, 0x00, 0x00, 0x00, 0x01)),
    )

    override fun onPoll(): List<ByteArray> = onConnect()

    override fun onBytesReceived(bytes: ByteArray): Boolean = synchronized(ioLock) {
        if (bytes.isEmpty()) return false
        rxBuf = if (rxBuf.size + bytes.size > MAX_RX_BUFFER) {
            bytes.takeLast(MAX_RX_BUFFER).toByteArray()
        } else {
            rxBuf + bytes
        }
        var updated = false
        for (frame in drainFrames()) {
            if (frame.opCode != OP_GET_SYS_INFO && frame.opCode != OP_NOTIFY_SYS_INFO) continue
            // RCSP System Info common TLV: [attrLen, attrType, ...value] starting after common function byte (index 1)
            val payload = frame.params
            if (payload.size < 4) continue
            var idx = if (payload[0] == SYS_FUNCTION_COMMON) 1 else 0
            while (idx + 1 < payload.size) {
                val len = payload[idx].toInt() and 0xFF
                if (len < 1 || idx + 1 + len > payload.size) break
                val attrType = payload[idx + 1].toInt() and 0xFF
                if (attrType == ATTR_BATTERY && len >= 2) {
                    val raw = payload[idx + 2].toInt() and 0xFF
                    val pct = (raw and 0x7F).takeIf { it in 0..100 }
                    val chg = pct != null && (raw and 0x80) != 0
                    _state.update { st -> st.copy(battery = st.battery.copy(single = BatteryUnit(pct, chg))) }
                    updated = true
                } else if (attrType == ATTR_TWS_BATTERY && len >= 4) {
                    val lRaw = payload[idx + 2].toInt() and 0xFF
                    val rRaw = payload[idx + 3].toInt() and 0xFF
                    val cRaw = payload[idx + 4].toInt() and 0xFF
                    val left = (lRaw and 0x7F).takeIf { it in 0..100 }
                    val right = (rRaw and 0x7F).takeIf { it in 0..100 }
                    val casePct = (cRaw and 0x7F).takeIf { it in 0..100 }
                    _state.update { st ->
                        st.copy(
                            battery = st.battery.copy(
                                left = BatteryUnit(left, left != null && (lRaw and 0x80) != 0),
                                right = BatteryUnit(right, right != null && (rRaw and 0x80) != 0),
                                case = BatteryUnit(casePct, casePct != null && (cRaw and 0x80) != 0),
                            ),
                        )
                    }
                    updated = true
                }
                idx += 1 + len
            }
        }
        updated
    }

    private fun drainFrames(): List<DecodedFrame> {
        val out = mutableListOf<DecodedFrame>()
        while (rxBuf.size >= 9) {
            val start = findPrefix(rxBuf)
            if (start < 0) {
                rxBuf = rxBuf.copyOfRange(maxOf(0, rxBuf.size - 2), rxBuf.size)
                break
            }
            if (start > 0) rxBuf = rxBuf.copyOfRange(start, rxBuf.size)
            if (rxBuf.size < 9) break
            val len = ((rxBuf[5].toInt() and 0xFF) shl 8) or (rxBuf[6].toInt() and 0xFF)
            if (len < 1 || len > MAX_FRAME_LEN) {
                rxBuf = rxBuf.copyOfRange(1, rxBuf.size)
                continue
            }
            val total = 7 + len + 1
            if (rxBuf.size < total) break
            if (rxBuf[7 + len] != SUFFIX) {
                rxBuf = rxBuf.copyOfRange(1, rxBuf.size)
                continue
            }
            val flags = rxBuf[3].toInt() and 0xFF
            val opCode = rxBuf[4]
            val params = rxBuf.copyOfRange(8, 7 + len)
            out += DecodedFrame(flags, opCode, params)
            rxBuf = rxBuf.copyOfRange(total, rxBuf.size)
        }
        return out
    }

    private fun findPrefix(buf: ByteArray): Int {
        for (i in 0..buf.size - 3) {
            if (buf[i] == PREFIX_0 && buf[i + 1] == PREFIX_1 && buf[i + 2] == PREFIX_2) return i
        }
        return -1
    }

    override fun buildCommand(action: ProtocolAction): List<ByteArray> = when (action) {
        ProtocolAction.RefreshBattery, ProtocolAction.RefreshAll -> onConnect()
        else -> emptyList()
    }

    internal fun encodeCommand(opCode: Byte, params: ByteArray = ByteArray(0)): ByteArray? {
        if (!writeGuard.isAllowed(opCode)) return null
        val seq = synchronized(ioLock) { (txSeq++ and 0xFF).toByte() }
        return buildRcspFrame(opCode, seq, params)
    }

    private fun buildRcspFrame(opCode: Byte, seq: Byte, params: ByteArray): ByteArray {
        val len = 1 + params.size
        val out = ByteArray(8 + params.size + 1)
        out[0] = PREFIX_0
        out[1] = PREFIX_1
        out[2] = PREFIX_2
        out[3] = 0x80.toByte()
        out[4] = opCode
        out[5] = ((len ushr 8) and 0xFF).toByte()
        out[6] = (len and 0xFF).toByte()
        out[7] = seq
        params.copyInto(out, 8)
        out[out.lastIndex] = SUFFIX
        return out
    }

    data class DecodedFrame(val flags: Int, val opCode: Byte, val params: ByteArray)

    fun decodeFrame(raw: ByteArray): DecodedFrame? {
        if (raw.size < 9) return null
        if (raw[0] != PREFIX_0 || raw[1] != PREFIX_1 || raw[2] != PREFIX_2) return null
        val flags = raw[3].toInt() and 0xFF
        val opCode = raw[4]
        val len = ((raw[5].toInt() and 0xFF) shl 8) or (raw[6].toInt() and 0xFF)
        if (len < 1 || 7 + len + 1 > raw.size || raw[7 + len] != SUFFIX) return null
        // Skip 1-byte seq at index 7
        val params = raw.copyOfRange(8, 7 + len)
        return DecodedFrame(flags, opCode, params)
    }

    companion object {
        private const val MAX_RX_BUFFER = 4096
        private const val MAX_FRAME_LEN = 1024
        const val SERVICE_UUID = "0000ae00-0000-1000-8000-00805f9b34fb"
        const val WRITE_CHAR_UUID = "0000ae01-0000-1000-8000-00805f9b34fb"
        const val NOTIFY_CHAR_UUID = "0000ae02-0000-1000-8000-00805f9b34fb"

        private const val PREFIX_0: Byte = 0xFE.toByte()
        private const val PREFIX_1: Byte = 0xDC.toByte()
        private const val PREFIX_2: Byte = 0xBA.toByte()
        private const val SUFFIX: Byte = 0xEF.toByte()

        private const val OP_GET_TARGET_INFO: Byte = 0x02
        private const val OP_GET_SYS_INFO: Byte = 0x07
        private const val OP_NOTIFY_SYS_INFO: Byte = 0x09

        private const val SYS_FUNCTION_COMMON: Byte = 0xFF.toByte()
        private const val ATTR_BATTERY = 0x00
        private const val ATTR_TWS_BATTERY = 0x0A

        private val ALLOWED_OPS = setOf(OP_GET_TARGET_INFO, OP_GET_SYS_INFO)
    }
}
