// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import androidx.core.util.size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.openbuds.protocol.ChipsetHint
import org.openbuds.protocol.DeviceIdentifier
import java.util.Collections
import java.util.UUID

data class ProbeReport(
    val deviceName: String,
    val sdpUuids: List<String>,
    val gattServiceUuids: List<String>,
    val chipsetHints: List<ChipsetHint>,
    val basBatteryPercent: Int? = null,
    val rfcommStatus: String = "",
    val bleScanNote: String = "",
    val notes: String = "",
) {
    fun formatText(): String = buildString {
        appendLine("OpenBuds Chipset & Service Fingerprint (Read-Only)")
        appendLine("Device: $deviceName")
        appendLine("Detected hints: ${chipsetHints.joinToString { it.label }.ifEmpty { "None yet" }}")
        if (basBatteryPercent != null) appendLine("BLE Battery Service (0x180F): $basBatteryPercent%")
        appendLine("SDP UUIDs (${sdpUuids.size}):")
        sdpUuids.forEach { appendLine("  - $it") }
        appendLine("BLE GATT Services (${gattServiceUuids.size}):")
        gattServiceUuids.forEach { appendLine("  - $it") }
        if (rfcommStatus.isNotEmpty()) appendLine("RFCOMM Check: $rfcommStatus")
        if (bleScanNote.isNotEmpty()) appendLine("BLE Scan: $bleScanNote")
        if (notes.isNotEmpty()) appendLine("Notes: $notes")
    }
}

/**
 * Read-only SDP, BLE GATT, passive BLE advertisement, and RFCOMM reachability probe used to
 * fingerprint unmapped earbuds (such as boAt Airdopes across BES, JieLi, Bluetrum, or Airoha SoCs)
 * without sending any unverified vendor commands.
 */
class HeadsetProbe(private val context: Context) {
    @SuppressLint("MissingPermission")
    suspend fun inspect(device: BluetoothDevice, timeoutMs: Long = 5_000L): ProbeReport {
        val name = runCatching { device.name }.getOrNull() ?: "Unknown"
        val sdpUuids = runCatching { device.uuids?.map { it.uuid.toString() }.orEmpty() }.getOrElse { emptyList() }
        val (directServices, directBas, directNote) = probeGatt(device, timeoutMs)

        val serviceList = directServices.toMutableList()
        var basLevel = directBas
        var note = directNote
        var bleScanNote = ""

        if (serviceList.isEmpty()) {
            val scanMatch = scanCompanionBle(name)
            bleScanNote = scanMatch.summary
            val companionDevice = scanMatch.device
            if (companionDevice != null && companionDevice.address != device.address) {
                val (leServices, leBas, leNote) = probeGatt(companionDevice, timeoutMs)
                serviceList += leServices
                if (basLevel == null) basLevel = leBas
                if (leServices.isNotEmpty()) note = leNote
            }
        }

        val rfcommSummary = probeRfcommPassive(device, sdpUuids)
        val hints = DeviceIdentifier.fingerprintUuids(sdpUuids + serviceList)
        return ProbeReport(
            deviceName = name,
            sdpUuids = sdpUuids,
            gattServiceUuids = serviceList.distinct(),
            chipsetHints = hints,
            basBatteryPercent = basLevel,
            rfcommStatus = rfcommSummary,
            bleScanNote = bleScanNote,
            notes = note,
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun probeGatt(
        device: BluetoothDevice,
        timeoutMs: Long,
    ): Triple<List<String>, Int?, String> {
        val serviceList = Collections.synchronizedList(mutableListOf<String>())
        val basRef = java.util.concurrent.atomic.AtomicReference<Int?>(null)
        val done = CompletableDeferred<Unit>()
        var note = ""

        val gatt = runCatching {
            device.connectGatt(
                context,
                false,
                object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                        if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                            if (!g.discoverServices()) {
                                done.complete(Unit)
                            }
                        } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                            done.complete(Unit)
                        }
                    }

                    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            for (svc in g.services) {
                                serviceList += svc.uuid.toString()
                            }
                        }
                        val basChar = g.getService(BAS_SERVICE_UUID)?.getCharacteristic(BATTERY_LEVEL_CHAR_UUID)
                        if (basChar != null) {
                            @Suppress("DEPRECATION")
                            if (!g.readCharacteristic(basChar)) {
                                done.complete(Unit)
                            }
                        } else {
                            done.complete(Unit)
                        }
                    }

                    @Deprecated("Deprecated in API 33")
                    @Suppress("DEPRECATION")
                    override fun onCharacteristicRead(
                        g: BluetoothGatt,
                        characteristic: BluetoothGattCharacteristic,
                        status: Int,
                    ) {
                        if (characteristic.uuid == BATTERY_LEVEL_CHAR_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                            basRef.set(characteristic.value?.firstOrNull()?.toInt()?.and(0xFF)?.takeIf { it in 0..100 })
                        }
                        done.complete(Unit)
                    }

                    override fun onCharacteristicRead(
                        g: BluetoothGatt,
                        characteristic: BluetoothGattCharacteristic,
                        value: ByteArray,
                        status: Int,
                    ) {
                        if (characteristic.uuid == BATTERY_LEVEL_CHAR_UUID && status == BluetoothGatt.GATT_SUCCESS) {
                            basRef.set(value.firstOrNull()?.toInt()?.and(0xFF)?.takeIf { it in 0..100 })
                        }
                        done.complete(Unit)
                    }
                },
                BluetoothDevice.TRANSPORT_LE,
            )
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            note = "GATT probe skipped: ${err.message}"
            null
        }

        if (gatt != null) {
            try {
                withTimeoutOrNull(timeoutMs) { done.await() } ?: run {
                    note = "GATT probe timed out on ${device.address} (BLE may advertise only while pairing or when companion app connects)"
                }
            } finally {
                runCatching { gatt.disconnect() }
                runCatching { gatt.close() }
            }
        }

        val snapshot = synchronized(serviceList) { serviceList.toList() }
        return Triple(snapshot, basRef.get(), note)
    }

    private data class BleScanMatch(val device: BluetoothDevice?, val summary: String)

    @SuppressLint("MissingPermission")
    private suspend fun scanCompanionBle(targetName: String): BleScanMatch = withContext(Dispatchers.IO) {
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
            ?: return@withContext BleScanMatch(null, "BLE scanner unavailable")
        val token = targetName.lowercase().split(" ").firstOrNull { it.length >= 4 } ?: targetName.lowercase()
        val matchedRef = java.util.concurrent.atomic.AtomicReference<BleScanMatch>(
            BleScanMatch(null, "No matching LE advertisement in 2.5s"),
        )

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val advName = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull() ?: ""
                val svcUuids = result.scanRecord?.serviceUuids?.map { it.uuid.toString() }.orEmpty()
                val mfgData = result.scanRecord?.manufacturerSpecificData
                val hasBluetrumMfg = mfgData?.get(0x0642) != null
                val hasAbMateUuid = svcUuids.any {
                    it.startsWith("0000ff01-", ignoreCase = true) ||
                        it.startsWith("0000fdb3-", ignoreCase = true)
                }
                if (advName.lowercase().contains(token) ||
                    advName.equals(targetName, ignoreCase = true) ||
                    hasBluetrumMfg ||
                    hasAbMateUuid
                ) {
                    val mfg = mfgData?.let { sparse ->
                        (0 until sparse.size).joinToString { idx ->
                            val key = sparse.keyAt(idx)
                            val data = sparse.valueAt(idx).joinToString("") { "%02x".format(it) }
                            "0x%04x=%s".format(key, data)
                        }
                    }.orEmpty()
                    matchedRef.set(
                        BleScanMatch(
                            device = result.device,
                            summary = "Matched ${result.device.address} name='$advName' svc=$svcUuids mfg=[$mfg]",
                        ),
                    )
                }
            }
        }

        var started = false
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, cb)
            started = true
            delay(2_500L)
            matchedRef.get()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            BleScanMatch(null, "BLE scan skipped: ${err.message}")
        } finally {
            if (started) {
                runCatching { scanner.stopScan(cb) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun probeRfcommPassive(device: BluetoothDevice, sdpUuids: List<String>): String = withContext(Dispatchers.IO) {
        val candidates = listOf(
            "BES_SPP" to DeviceIdentifier.BES_OTA_UUID,
            "SPP" to DeviceIdentifier.SPP_UUID,
        ).filter { (_, uuid) -> sdpUuids.any { it.equals(uuid, ignoreCase = true) } }
        if (candidates.isEmpty()) return@withContext ""

        val results = candidates.map { (label, uuid) ->
            var socket: android.bluetooth.BluetoothSocket? = null
            try {
                socket = device.createRfcommSocketToServiceRecord(UUID.fromString(uuid))
                socket.connect()
                var bannerHex = ""
                runCatching {
                    val buf = ByteArray(128)
                    val waitUntil = System.currentTimeMillis() + 450L
                    while (System.currentTimeMillis() < waitUntil && socket.inputStream.available() == 0) {
                        delay(50)
                    }
                    val avail = socket.inputStream.available()
                    if (avail > 0) {
                        val n = socket.inputStream.read(buf, 0, minOf(avail, buf.size))
                        if (n > 0) {
                            bannerHex = buf.take(n).joinToString("") { "%02x".format(it) }
                        }
                    }
                }
                if (bannerHex.isNotEmpty()) "$label=open(rx=$bannerHex)" else "$label=open"
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                "$label=closed(${err.javaClass.simpleName})"
            } finally {
                runCatching { socket?.close() }
            }
        }
        results.joinToString(", ")
    }

    companion object {
        private val BAS_SERVICE_UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        private val BATTERY_LEVEL_CHAR_UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    }
}
