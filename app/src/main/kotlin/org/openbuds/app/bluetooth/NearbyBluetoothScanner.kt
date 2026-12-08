// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.util.forEach
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.openbuds.app.data.DeviceCatalogSyncRepository
import org.openbuds.protocol.DeviceFingerprint
import org.openbuds.protocol.DeviceIdentifier
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.ProtocolRegistry
import java.util.concurrent.ConcurrentHashMap

data class NearbyDiscoveredDevice(
    val address: String,
    val name: String,
    val brandLabel: String,
    val family: DriverFamily,
    val rssi: Int,
    val isAudioCandidate: Boolean = true,
)

sealed interface PairingState {
    data object Idle : PairingState
    data class Pairing(
        val address: String,
        val name: String,
        val brandLabel: String,
        val family: DriverFamily,
        val statusText: String = "ESTABLISHING LINK",
    ) : PairingState

    data class Failed(
        val address: String,
        val name: String,
        val reason: String,
    ) : PairingState
}

/**
 * Discovers unbonded nearby earbuds/audio hardware via simultaneous BLE + Classic Bluetooth
 * inquiry inside the app, and performs in-app bonding + profile wakeup on tap.
 */
class NearbyBluetoothScanner(
    private val context: Context,
    private val catalogRepo: DeviceCatalogSyncRepository,
    private val onBondUpdated: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val btManager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = btManager?.adapter

    private val discovered = ConcurrentHashMap<String, NearbyDiscoveredDevice>()

    private val _nearbyDevices = MutableStateFlow<List<NearbyDiscoveredDevice>>(emptyList())
    val nearbyDevices: StateFlow<List<NearbyDiscoveredDevice>> = _nearbyDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _bluetoothEnabled = MutableStateFlow(adapter?.isEnabled == true)
    val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled.asStateFlow()

    private val _pairingState = MutableStateFlow<PairingState>(PairingState.Idle)
    val pairingState: StateFlow<PairingState> = _pairingState.asStateFlow()

    private var scanTimeoutJob: Job? = null
    private var pairingJob: Job? = null
    private var scanReceiver: BroadcastReceiver? = null
    private var bondReceiver: BroadcastReceiver? = null
    private var bleCallback: ScanCallback? = null

    fun hasScanPermission(): Boolean = if (Build.VERSION.SDK_INT >= 31) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        val btAdapter = adapter
        _bluetoothEnabled.value = btAdapter?.isEnabled == true
        if (btAdapter == null || btAdapter.isEnabled != true || !hasScanPermission()) {
            stopScan()
            return
        }
        if (_pairingState.value is PairingState.Pairing) return

        stopScanInternal(clearResults = false)
        _isScanning.value = true
        registerScanReceiver()

        // Classic inquiry catches buds in classic discoverable pairing mode.
        runCatching {
            if (btAdapter.isDiscovering) btAdapter.cancelDiscovery()
            btAdapter.startDiscovery()
        }

        // BLE scan catches Fast Pair / vendor BLE advertisements and RSSI in real time.
        val scanner = runCatching { btAdapter.bluetoothLeScanner }.getOrNull()
        if (scanner != null) {
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handleBleResult(result)
                }

                override fun onBatchScanResults(results: MutableList<ScanResult>) {
                    results.forEach(::handleBleResult)
                }

                override fun onScanFailed(errorCode: Int) {
                    android.util.Log.w("OpenBudsScan", "BLE scan failed with code $errorCode")
                }
            }
            bleCallback = cb
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            runCatching { scanner.startScan(null, settings, cb) }
        }

        scanTimeoutJob = scope.launch {
            delay(14_000L)
            stopScan()
        }
    }

    fun stopScan() {
        stopScanInternal(clearResults = false)
    }

    fun dismissPairingState() {
        pairingJob?.cancel()
        pairingJob = null
        unregisterBondReceiver()
        _pairingState.value = PairingState.Idle
    }

    @SuppressLint("MissingPermission")
    fun pairAndConnect(
        address: String,
        onPairedAndReady: (String) -> Unit,
    ) {
        val btAdapter = adapter ?: return
        _bluetoothEnabled.value = btAdapter.isEnabled
        if (!btAdapter.isEnabled || !hasScanPermission()) return

        stopScanInternal(clearResults = false)
        pairingJob?.cancel()
        unregisterBondReceiver()

        val candidate = discovered[address]
        val device = runCatching { btAdapter.getRemoteDevice(address) }.getOrNull() ?: return
        val deviceName = candidate?.name ?: runCatching { device.name }.getOrNull() ?: address
        val family = candidate?.family ?: DriverFamily.UNIVERSAL_ONLY
        val brandLabel = candidate?.brandLabel ?: "BLUETOOTH AUDIO"

        if (runCatching { device.bondState }.getOrNull() == BluetoothDevice.BOND_BONDED) {
            onBondUpdated()
            onPairedAndReady(address)
            return
        }

        pairingJob = scope.launch {
            _pairingState.value = PairingState.Pairing(
                address = address,
                name = deviceName,
                brandLabel = brandLabel,
                family = family,
                statusText = "PAIRING VIA BLUETOOTH",
            )

            val bondResult = CompletableDeferred<Int>()
            val br = object : BroadcastReceiver() {
                @Suppress("DEPRECATION")
                override fun onReceive(ctx: Context, intent: Intent) {
                    if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                    val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                    if (!dev.address.equals(address, ignoreCase = true)) return
                    val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    if (state == BluetoothDevice.BOND_BONDED || state == BluetoothDevice.BOND_NONE) {
                        bondResult.complete(state)
                    }
                }
            }
            bondReceiver = br
            val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(br, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(br, filter)
            }

            val initiated = runCatching { device.createBond() }.getOrDefault(false)
            if (!initiated) {
                unregisterBondReceiver()
                _pairingState.value = PairingState.Failed(
                    address = address,
                    name = deviceName,
                    reason = "Could not start pairing for $deviceName. Hold pairing button on the case and retry.",
                )
                return@launch
            }

            val settledState = withTimeoutOrNull(25_000L) { bondResult.await() }
            unregisterBondReceiver()

            if (settledState == BluetoothDevice.BOND_BONDED) {
                discovered.remove(address)
                publishSortedDevices()
                onBondUpdated()

                _pairingState.value = PairingState.Pairing(
                    address = address,
                    name = deviceName,
                    brandLabel = brandLabel,
                    family = family,
                    statusText = "ESTABLISHING LINK",
                )
                requestAudioProfileConnection(btAdapter, device)
                runCatching { device.fetchUuidsWithSdp() }
                delay(1400L)
                onBondUpdated()
                _pairingState.value = PairingState.Idle
                onPairedAndReady(address)
            } else {
                _pairingState.value = PairingState.Failed(
                    address = address,
                    name = deviceName,
                    reason = "Pairing cancelled or timed out. Put $deviceName into pairing mode and try again.",
                )
            }
        }
    }

    fun shutdown() {
        stopScanInternal(clearResults = true)
        dismissPairingState()
        scope.cancel()
    }

    @SuppressLint("MissingPermission")
    private fun handleBleResult(result: ScanResult) {
        val dev = result.device ?: return
        if (runCatching { dev.bondState }.getOrNull() == BluetoothDevice.BOND_BONDED) {
            if (discovered.remove(dev.address) != null) publishSortedDevices()
            return
        }
        val record = result.scanRecord
        val rawName = record?.deviceName?.takeIf { it.isNotBlank() }
            ?: runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() }
        val gattUuids = record?.serviceUuids?.map { it.uuid.toString() }.orEmpty()
        val companyIds = mutableSetOf<Int>().apply {
            record?.manufacturerSpecificData?.forEach { key, _ -> add(key) }
        }
        val catalogMatch = rawName?.let { catalogRepo.findModel(it) }
        val fp = DeviceFingerprint(
            name = rawName.orEmpty(),
            address = dev.address,
            gattServiceUuids = gattUuids,
            bleCompanyIds = companyIds,
        )
        val factory = ProtocolRegistry.resolve(fp, catalogMatch)
        val auto = DeviceIdentifier.identify(rawName.orEmpty(), gattUuids, dev.address)
        val family = factory?.family ?: auto.family

        val majorClass = runCatching { dev.bluetoothClass?.majorDeviceClass }.getOrNull()
        val isAudio = majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
            family != DriverFamily.UNIVERSAL_ONLY
        if (rawName.isNullOrBlank() && family == DriverFamily.UNIVERSAL_ONLY) return

        val displayName = rawName ?: (catalogMatch?.modelName ?: factory?.displayBrand ?: dev.address)
        val brandLabel = (factory?.displayBrand ?: auto.displayBrand).uppercase()
        upsertDevice(
            NearbyDiscoveredDevice(
                address = dev.address,
                name = displayName,
                brandLabel = brandLabel,
                family = family,
                rssi = result.rssi,
                isAudioCandidate = isAudio,
            ),
        )
    }

    @SuppressLint("MissingPermission")
    private fun handleClassicFound(device: BluetoothDevice, rssi: Int) {
        if (runCatching { device.bondState }.getOrNull() == BluetoothDevice.BOND_BONDED) {
            if (discovered.remove(device.address) != null) publishSortedDevices()
            return
        }
        val rawName = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
        val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        val isAudio = majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
            rawName?.let { n ->
                val l = n.lowercase()
                listOf("buds", "ear", "pod", "boat", "airdopes", "jabra", "soundcore", "sony", "bose", "jbl", "realme", "oneplus", "beats")
                    .any { it in l }
            } == true

        if (rawName == null && !isAudio) return
        val uuids = runCatching { device.uuids?.map { it.uuid.toString() }.orEmpty() }.getOrElse { emptyList() }
        val catalogMatch = rawName?.let { catalogRepo.findModel(it) }
        val fp = DeviceFingerprint(name = rawName.orEmpty(), address = device.address, sdpUuids = uuids)
        val factory = ProtocolRegistry.resolve(fp, catalogMatch)
        val auto = DeviceIdentifier.identify(rawName.orEmpty(), uuids, device.address)
        val family = factory?.family ?: auto.family
        val brandLabel = (factory?.displayBrand ?: auto.displayBrand).uppercase()

        upsertDevice(
            NearbyDiscoveredDevice(
                address = device.address,
                name = rawName ?: device.address,
                brandLabel = brandLabel,
                family = family,
                rssi = rssi,
                isAudioCandidate = isAudio || family != DriverFamily.UNIVERSAL_ONLY,
            ),
        )
    }

    private fun upsertDevice(entry: NearbyDiscoveredDevice) {
        val existing = discovered[entry.address]
        val merged = if (existing == null) {
            entry
        } else {
            val betterFamily = if (entry.family != DriverFamily.UNIVERSAL_ONLY) entry.family else existing.family
            val betterBrand = if (entry.family != DriverFamily.UNIVERSAL_ONLY) entry.brandLabel else existing.brandLabel
            val betterName = if (entry.name != entry.address) entry.name else existing.name
            entry.copy(
                name = betterName,
                family = betterFamily,
                brandLabel = betterBrand,
                isAudioCandidate = entry.isAudioCandidate || existing.isAudioCandidate,
            )
        }
        discovered[entry.address] = merged
        publishSortedDevices()
    }

    private fun publishSortedDevices() {
        _nearbyDevices.value = discovered.values
            .sortedWith(
                compareByDescending<NearbyDiscoveredDevice> { it.family != DriverFamily.UNIVERSAL_ONLY }
                    .thenByDescending { it.isAudioCandidate }
                    .thenByDescending { it.rssi },
            )
            .take(12)
    }

    @SuppressLint("MissingPermission")
    private fun stopScanInternal(clearResults: Boolean) {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        _isScanning.value = false
        unregisterScanReceiver()

        val btAdapter = adapter
        if (btAdapter != null && hasScanPermission()) {
            runCatching { if (btAdapter.isDiscovering) btAdapter.cancelDiscovery() }
            bleCallback?.let { cb ->
                runCatching { btAdapter.bluetoothLeScanner?.stopScan(cb) }
            }
        }
        bleCallback = null
        if (clearResults) {
            discovered.clear()
            _nearbyDevices.value = emptyList()
        }
    }

    private fun registerScanReceiver() {
        if (scanReceiver != null) return
        val br = object : BroadcastReceiver() {
            @Suppress("DEPRECATION")
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                        val rawRssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                        val rssi = if (rawRssi == Short.MIN_VALUE) -64 else rawRssi.toInt()
                        handleClassicFound(dev, rssi)
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                        if (bleCallback == null) _isScanning.value = false
                    }
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                        _bluetoothEnabled.value = st == BluetoothAdapter.STATE_ON
                        if (st != BluetoothAdapter.STATE_ON) stopScan()
                    }
                }
            }
        }
        scanReceiver = br
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(br, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(br, filter)
        }
    }

    private fun unregisterScanReceiver() {
        scanReceiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        scanReceiver = null
    }

    private fun unregisterBondReceiver() {
        bondReceiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        bondReceiver = null
    }

    @SuppressLint("MissingPermission")
    private fun requestAudioProfileConnection(btAdapter: BluetoothAdapter, device: BluetoothDevice) {
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                runCatching {
                    val connectMethod = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java)
                    connectMethod.invoke(proxy, device)
                }
                btAdapter.closeProfileProxy(profile, proxy)
            }

            override fun onServiceDisconnected(profile: Int) {}
        }
        runCatching { btAdapter.getProfileProxy(context, listener, BluetoothProfile.A2DP) }
        runCatching { btAdapter.getProfileProxy(context, listener, BluetoothProfile.HEADSET) }
    }
}
