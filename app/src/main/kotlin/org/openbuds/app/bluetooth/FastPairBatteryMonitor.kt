// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.ParcelUuid
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.fastpair.FastPairStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Passively observes Google Fast Pair battery/docking updates via:
 * 1. Fast Pair Message Stream RFCOMM (`df21fe2c-...`), strictly read-only.
 * 2. Public BLE Fast Pair Service Data (`0xFE2C`) advertisements for real-time L/R/Case
 *    charging & single-bud docking updates when the headset broadcasts over BLE.
 */
class FastPairBatteryMonitor {
    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var closed = false

    @SuppressLint("MissingPermission")
    suspend fun observe(
        device: BluetoothDevice,
        onBattery: (BatteryStatus) -> Unit,
        onModelId: (String) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        closed = false
        try {
            val s = device.createRfcommSocketToServiceRecord(UUID.fromString(FastPairStream.SERVICE_UUID))
            socket = s
            s.connect()
            Log.i(TAG, "Fast Pair RFCOMM stream connected for ${device.address}")
            val buf = ByteArray(512)
            var have = 0
            val input = s.inputStream
            while (isActive && !closed) {
                val n = input.read(buf, have, buf.size - have)
                if (n <= 0) break
                have += n
                val (msgs, used) = FastPairStream.split(buf, have)
                if (used > 0) {
                    System.arraycopy(buf, used, buf, 0, have - used)
                    have -= used
                } else if (have == buf.size) {
                    have = 0
                }
                for (msg in msgs) {
                    FastPairStream.parseBattery(msg)?.let { batt ->
                        Log.d(TAG, "Fast Pair RFCOMM battery: L=${batt.left} R=${batt.right} C=${batt.case}")
                        onBattery(batt)
                    }
                    FastPairStream.parseModelId(msg)?.let(onModelId)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // GMS or headset may hold exclusive SCN or reject secondary connections; fail silently.
        } finally {
            close()
        }
    }

    /**
     * Passively listens for BLE Fast Pair `0xFE2C` Service Data advertisements carrying live
     * L/R/Case battery & charging flags. Matches the active connected headset by MAC, name,
     * or close proximity + battery consistency to avoid cross-talk from nearby earbuds.
     */
    @SuppressLint("MissingPermission")
    suspend fun observeBleBattery(
        adapter: BluetoothAdapter?,
        targetAddress: String,
        targetName: String,
        currentReferenceBattery: () -> BatteryStatus?,
        onBattery: (BatteryStatus) -> Unit,
    ) {
        val scanner = adapter?.bluetoothLeScanner ?: return
        val fastPairUuid = ParcelUuid(UUID.fromString(FastPairStream.BLE_SERVICE_UUID))
        // Fast Pair broadcasts 0xFE2C in Service Data (AD 0x16), not the Service UUID list (AD 0x03).
        val filter = ScanFilter.Builder()
            .setServiceData(fastPairUuid, byteArrayOf(), byteArrayOf())
            .build()

        // Retry with backoff if Android temporarily throttles scans; prefer LOW_LATENCY for instant
        // dock/undock detection while connected, falling back to BALANCED on repeated scan failure.
        val scanModes = intArrayOf(
            ScanSettings.SCAN_MODE_LOW_LATENCY,
            ScanSettings.SCAN_MODE_LOW_LATENCY,
            ScanSettings.SCAN_MODE_BALANCED,
        )
        for (attempt in scanModes.indices) {
            val mode = scanModes[attempt]
            val settings = ScanSettings.Builder()
                .setScanMode(mode)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setReportDelay(0L)
                .build()

            val failedErrorCode = suspendCancellableCoroutine<Int?> { cont ->
                val callback = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        handleBleResult(result, fastPairUuid, targetAddress, targetName, currentReferenceBattery, onBattery)
                    }

                    override fun onBatchScanResults(results: MutableList<ScanResult>) {
                        results.forEach {
                            handleBleResult(it, fastPairUuid, targetAddress, targetName, currentReferenceBattery, onBattery)
                        }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        Log.w(TAG, "Fast Pair BLE 0xFE2C scan failed (errorCode=$errorCode, mode=$mode)")
                        if (cont.isActive) cont.resume(errorCode)
                    }
                }

                try {
                    scanner.startScan(listOf(filter), settings, callback)
                    Log.i(TAG, "Fast Pair BLE 0xFE2C battery scan started for $targetName (mode=$mode)")
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
                    return@suspendCancellableCoroutine
                }

                cont.invokeOnCancellation {
                    runCatching { scanner.stopScan(callback) }
                    Log.d(TAG, "Fast Pair BLE 0xFE2C battery scan stopped")
                }
            }
            if (failedErrorCode == null) break
            delay(1_500L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleBleResult(
        result: ScanResult,
        fastPairUuid: ParcelUuid,
        targetAddress: String,
        targetName: String,
        currentReferenceBattery: () -> BatteryStatus?,
        onBattery: (BatteryStatus) -> Unit,
    ) {
        val serviceData = result.scanRecord?.getServiceData(fastPairUuid) ?: return
        val parsed = FastPairStream.parseBleServiceData(serviceData) ?: return

        val macMatches = result.device?.address.equals(targetAddress, ignoreCase = true)
        val advName = result.scanRecord?.deviceName ?: runCatching { result.device?.name }.getOrNull()
        val nameMatches = !advName.isNullOrBlank() && targetName.isNotBlank() &&
            (advName.contains(targetName, ignoreCase = true) || targetName.contains(advName, ignoreCase = true))

        val ref = currentReferenceBattery()
        val closeAndConsistent = isBatteryConsistent(parsed, ref, result.rssi)

        if (macMatches || nameMatches || closeAndConsistent) {
            Log.d(
                TAG,
                "Fast Pair BLE 0xFE2C matched (rssi=${result.rssi}): L=${parsed.left} R=${parsed.right} C=${parsed.case}",
            )
            onBattery(parsed)
        } else {
            Log.d(
                TAG,
                "Fast Pair BLE 0xFE2C ignored (rssi=${result.rssi}, addr=${result.device?.address}): L=${parsed.left} R=${parsed.right} C=${parsed.case} vs ref=$ref",
            )
        }
    }

    private fun isBatteryConsistent(candidate: BatteryStatus, ref: BatteryStatus?, rssi: Int): Boolean {
        if (ref == null || rssi < -68) return false
        val pairs = listOf(
            candidate.left.percent to ref.left.percent,
            candidate.right.percent to ref.right.percent,
            candidate.case.percent to ref.case.percent,
        )
        var comparable = 0
        var matchedLoose = 0
        var matchedTight = 0
        for ((candPct, refPct) in pairs) {
            if (candPct != null && refPct != null) {
                comparable++
                val diff = abs(candPct - refPct)
                if (diff <= 6) matchedLoose++
                if (diff <= 3) matchedTight++
            }
        }
        if (comparable == 0) {
            val singleRef = ref.single.percent ?: return false
            val candBuds = listOfNotNull(candidate.left.percent, candidate.right.percent, candidate.single.percent)
            return rssi >= -62 && candBuds.any { abs(it - singleRef) <= 5 }
        }
        // Require >= 2 matching components at normal proximity, or tight <= 3% match at desk/on-body range
        // (>= -68 dBm) when only 1 component is comparable during single-bud docking.
        return (comparable >= 2 && matchedLoose == comparable) ||
            (comparable == 1 && matchedTight == 1 && rssi >= -68)
    }

    fun close() {
        closed = true
        runCatching { socket?.close() }
        socket = null
    }

    companion object {
        private const val TAG = "OpenBudsLink"
    }
}
