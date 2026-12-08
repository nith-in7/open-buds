// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol

import kotlinx.coroutines.flow.Flow

/** Transport endpoint descriptor supplied by a [ProtocolDriverFactory] or catalog model. */
sealed interface TransportSpec {
    data object None : TransportSpec

    data class Rfcomm(
        val uuids: List<String>,
        val fallbackChannel: Int? = null,
        val preferInsecure: Boolean = false,
    ) : TransportSpec

    data class BleGatt(
        val serviceUuid: String,
        val writeCharUuid: String,
        val notifyCharUuid: String,
        val mtu: Int = 247,
    ) : TransportSpec
}

/** Platform-agnostic byte stream link (implemented by Android RFCOMM SPP or BLE GATT). */
interface LinkTransport {
    suspend fun connect()
    suspend fun write(data: ByteArray)
    fun reads(): Flow<ByteArray>
    fun close()
}

/** Hardware discovery fingerprint collected before selecting a protocol driver. */
data class DeviceFingerprint(
    val name: String,
    val address: String = "",
    val sdpUuids: List<String> = emptyList(),
    val gattServiceUuids: List<String> = emptyList(),
    val bleCompanyIds: Set<Int> = emptySet(),
) {
    val allUuidsLower: Set<String> by lazy {
        (sdpUuids + gattServiceUuids).map { it.trim().lowercase() }.toSet()
    }
}
