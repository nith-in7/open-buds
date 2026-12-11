// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.openbuds.app.data.DeviceCatalogSyncRepository
import org.openbuds.protocol.BatteryStatus
import org.openbuds.protocol.BatteryUnit
import org.openbuds.protocol.BudPlacement
import org.openbuds.protocol.DeviceCapabilities
import org.openbuds.protocol.DeviceFingerprint
import org.openbuds.protocol.DeviceIdentifier
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.EarbudDriver
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.LinkTransport
import org.openbuds.protocol.NoiseMode
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.ProtocolRegistry
import org.openbuds.protocol.TransportSpec
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.catalog.ModelSpec
import java.io.IOException

/** Explicit connection lifecycle so the UI only navigates once connected. */
sealed interface ConnectionPhase {
    data object Idle : ConnectionPhase
    data class Connecting(val address: String, val name: String) : ConnectionPhase
    data class Connected(val address: String, val isDemo: Boolean = false) : ConnectionPhase
    data class Failed(
        val address: String,
        val name: String,
        val reason: String,
        val title: String = "CONNECTION BLOCKED",
        val vendorPackage: String? = null,
        val vendorAppName: String? = null,
    ) : ConnectionPhase
}

/**
 * Orchestrates active device sessions over [LinkTransport] (RFCOMM SPP or BLE GATT),
 * resolving drivers dynamically via [ProtocolRegistry] and running [DemoDriver] for previews.
 */
class EarbudsConnectionManager(
    private val context: Context,
    private val catalogRepo: DeviceCatalogSyncRepository = DeviceCatalogSyncRepository(context),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(EarbudState())
    val state: StateFlow<EarbudState> = _state.asStateFlow()

    private val _cachedDeviceStates = MutableStateFlow<Map<String, EarbudState>>(emptyMap())
    val cachedDeviceStates: StateFlow<Map<String, EarbudState>> = _cachedDeviceStates.asStateFlow()

    private val _phase = MutableStateFlow<ConnectionPhase>(ConnectionPhase.Idle)
    val phase: StateFlow<ConnectionPhase> = _phase.asStateFlow()

    private val _isDemoMode = MutableStateFlow(false)
    val isDemoMode: StateFlow<Boolean> = _isDemoMode.asStateFlow()

    private val _probeReport = MutableStateFlow<ProbeReport?>(null)
    val probeReport: StateFlow<ProbeReport?> = _probeReport.asStateFlow()

    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    private val _linkError = MutableStateFlow<String?>(null)

    private val probe = HeadsetProbe(context)
    private val fastPairMonitor = FastPairBatteryMonitor()
    private val deviceMonitor: BluetoothDeviceMonitor = BluetoothDeviceMonitor(
        context = context,
        catalogRepo = catalogRepo,
        onDeviceDisconnected = { addr ->
            val key = addr.uppercase()
            _cachedDeviceStates.update { it - key }
            previewFailedAddresses.remove(key)
            deviceMonitor.clearLastNoiseMode(addr)
            if (!_isDemoMode.value && activeAddress != null && activeAddress.equals(addr, ignoreCase = true)) {
                android.util.Log.i("OpenBudsLink", "Bluetooth disconnected for $addr; closing OpenBuds session")
                disconnect()
            }
        },
        onBluetoothTurnedOff = {
            _cachedDeviceStates.value = emptyMap()
            previewFailedAddresses.clear()
            if (!_isDemoMode.value && activeAddress != null) {
                android.util.Log.i("OpenBudsLink", "Bluetooth turned off; closing OpenBuds session")
                disconnect()
            }
        },
        onBatteryLevelBroadcast = { addr, snapshot ->
            if (addr != null && addr.equals(activeAddress, ignoreCase = true)) {
                lastSystemBattery = snapshot
                val driverSnapshot = lastDriverState
                val freshFp = freshFastPairBattery()
                if (driverSnapshot != null) {
                    publishLiveState(
                        combineDriverDisplayState(
                            driverState = driverSnapshot,
                            systemBattery = snapshot,
                            stickyError = _linkError.value,
                            fastPairBattery = freshFp,
                            hasVendorSplitBattery = hasVendorSplitBattery,
                        ),
                    )
                } else if (activeDriver == null && _state.value.connected) {
                    publishLiveState(
                        combineDriverDisplayState(
                            driverState = _state.value,
                            systemBattery = snapshot,
                            stickyError = _linkError.value,
                            fastPairBattery = freshFp,
                            hasVendorSplitBattery = false,
                        ),
                    )
                }
            } else if (addr != null) {
                val key = addr.uppercase()
                _cachedDeviceStates.update { current ->
                    val existing = current[key]
                    if (existing != null) {
                        val hasVendor = existing.protocolName != "System Battery" &&
                            (existing.battery.left.percent != null || existing.battery.right.percent != null)
                        current + (
                            key to combineDriverDisplayState(
                                driverState = existing,
                                systemBattery = snapshot,
                                stickyError = null,
                                fastPairBattery = null,
                                hasVendorSplitBattery = hasVendor,
                            )
                        )
                    } else {
                        current
                    }
                }
            }
        },
    )
    private val nearbyScanner = NearbyBluetoothScanner(
        context = context,
        catalogRepo = catalogRepo,
        onBondUpdated = { deviceMonitor.refreshPairedDevices() },
    )

    val pairedDevices: StateFlow<List<PairedEarbudItem>> get() = deviceMonitor.pairedDevices
    val nearbyDevices: StateFlow<List<NearbyDiscoveredDevice>> get() = nearbyScanner.nearbyDevices
    val isScanningNearby: StateFlow<Boolean> get() = nearbyScanner.isScanning
    val bluetoothEnabled: StateFlow<Boolean> get() = nearbyScanner.bluetoothEnabled
    val pairingState: StateFlow<PairingState> get() = nearbyScanner.pairingState

    private val _activeDeviceAddress = MutableStateFlow<String?>(null)
    val activeDeviceAddress: StateFlow<String?> = _activeDeviceAddress.asStateFlow()

    private fun setActiveAddress(addr: String?) {
        activeAddress = addr
        _activeDeviceAddress.value = addr
    }

    private var activeAddress: String? = null
    @Volatile
    private var silentHomePreview: Boolean = false
    private val previewFailedAddresses = HashSet<String>()
    @Volatile
    private var manualDisconnect: Boolean = false
    @Volatile
    private var lastSystemBattery: SystemBatterySnapshot? = null
    @Volatile
    private var lastFastPairBattery: BatteryStatus? = null
    @Volatile
    private var lastFastPairUpdatedAtMs: Long = 0L
    @Volatile
    private var hasVendorSplitBattery: Boolean = false
    @Volatile
    private var lastDriverState: EarbudState? = null
    private val writeMutex = Mutex()
    private val readBackJobs = HashMap<Class<out ProtocolAction>, Job>()
    private var activeDriver: EarbudDriver? = null
    private var transport: LinkTransport? = null
    private var connectionJob: Job? = null
    private var driverSyncJob: Job? = null
    private var pollJob: Job? = null
    private var fastPairJob: Job? = null
    private var probeJob: Job? = null

    fun clearLastError() {
        _linkError.value = null
        _state.update { it.copy(lastError = null) }
    }

    fun setDriverOverride(address: String, family: DriverFamily?) {
        deviceMonitor.setDriverOverride(address, family)
        previewFailedAddresses.remove(address.uppercase())
        if (silentHomePreview && activeAddress.equals(address, ignoreCase = true)) {
            disconnect()
            observeHomePreviewDevice(address)
        }
    }

    fun renameDevice(address: String, newName: String): DeviceActionResult {
        val result = deviceMonitor.renameDevice(address, newName)
        val resolved = deviceMonitor.resolveDisplayName(address)
        val key = address.uppercase()
        _cachedDeviceStates.update { current ->
            val prev = current[key] ?: return@update current
            current + (key to prev.copy(deviceName = resolved))
        }
        if (!_isDemoMode.value && activeAddress.equals(address, ignoreCase = true)) {
            _state.update { it.copy(deviceName = resolved) }
        }
        return result
    }

    fun disconnectBluetoothAudio(address: String, onComplete: (DeviceActionResult) -> Unit) {
        val key = address.uppercase()
        previewFailedAddresses.remove(key)
        _cachedDeviceStates.update { it - key }
        if (!_isDemoMode.value && activeAddress.equals(address, ignoreCase = true)) {
            disconnect()
        }
        deviceMonitor.disconnectBluetoothAudio(address, onComplete)
    }

    fun unpairDevice(address: String): DeviceActionResult {
        val key = address.uppercase()
        previewFailedAddresses.remove(key)
        _cachedDeviceStates.update { it - key }
        if (!_isDemoMode.value && activeAddress.equals(address, ignoreCase = true)) {
            disconnect()
        }
        return deviceMonitor.unpairDevice(address)
    }

    fun queryConnectedAudioProfiles() = deviceMonitor.queryConnectedAudioProfiles()

    fun refreshPairedDevices() {
        deviceMonitor.refreshPairedDevices()
        val active = activeAddress
        if (active != null && !_isDemoMode.value && !deviceMonitor.isDeviceConnectedByAddress(active)) {
            disconnect()
        }
    }

    /** Re-queries full hardware state on the active live link (e.g. when returning to the app). */
    fun refreshActiveState() {
        if (!_isDemoMode.value && activeDriver != null && transport != null) {
            sendAction(ProtocolAction.RefreshAll)
        }
    }

    fun startNearbyScan() = nearbyScanner.startScan()

    fun stopNearbyScan() = nearbyScanner.stopScan()

    fun pairAndConnectDevice(address: String) {
        nearbyScanner.pairAndConnect(address) { readyAddress ->
            connectDevice(readyAddress)
        }
    }

    fun dismissPairingState() = nearbyScanner.dismissPairingState()

    /**
     * Silently warms telemetry (Fast Pair BLE + vendor driver read loop) for the currently selected
     * Bluetooth-connected device on the Home screen so 3D docking/charging matches real hardware
     * before entering Device Controls. Never shows ConnectionPhase errors on Home.
     */
    @SuppressLint("MissingPermission")
    fun observeHomePreviewDevice(address: String?) {
        if (_isDemoMode.value || _phase.value is ConnectionPhase.Connected || _phase.value is ConnectionPhase.Connecting) {
            return
        }
        if (address == null) {
            if (silentHomePreview) disconnect()
            return
        }
        val failedPhase = _phase.value as? ConnectionPhase.Failed
        if (failedPhase != null && failedPhase.address.equals(address, ignoreCase = true)) {
            return
        }
        if (silentHomePreview && activeAddress.equals(address, ignoreCase = true) &&
            (connectionJob?.isActive == true || fastPairJob?.isActive == true)
        ) {
            return
        }
        if (!deviceMonitor.isDeviceConnectedByAddress(address)) {
            if (silentHomePreview) disconnect()
            return
        }
        connectInternal(address = address, silentPreview = true)
    }

    /**
     * Exits Device Controls back to Home while downgrading an active Bluetooth session into a silent
     * Home preview so the Home 3D card keeps receiving live docking/charging updates without an RFCOMM drop.
     */
    fun returnToHome() {
        val addr = activeAddress
        val canKeepAlive = !_isDemoMode.value &&
            addr != null &&
            transport != null &&
            connectionJob?.isActive == true &&
            deviceMonitor.isDeviceConnectedByAddress(addr)
        if (!canKeepAlive) {
            disconnect()
            return
        }
        silentHomePreview = true
        probeJob?.cancel()
        probeJob = null
        _isProbing.value = false
        _probeReport.value = null
        _phase.value = ConnectionPhase.Idle
    }

    @SuppressLint("MissingPermission")
    fun connectDevice(address: String) {
        nearbyScanner.stopScan()
        previewFailedAddresses.remove(address.uppercase())
        if (!_isDemoMode.value &&
            silentHomePreview &&
            activeAddress.equals(address, ignoreCase = true) &&
            transport != null &&
            connectionJob?.isActive == true
        ) {
            silentHomePreview = false
            _linkError.value = null
            _phase.value = ConnectionPhase.Connected(address = address, isDemo = false)
            return
        }
        connectInternal(address = address, silentPreview = false)
    }

    @SuppressLint("MissingPermission")
    private fun connectInternal(address: String, silentPreview: Boolean) {
        disconnect()
        silentHomePreview = silentPreview
        _isDemoMode.value = false
        setActiveAddress(address)
        val adapter = deviceMonitor.adapter
        val device = adapter?.getRemoteDevice(address) ?: return
        val name = runCatching { device.name }.getOrNull() ?: address
        if (adapter.isEnabled != true) {
            setActiveAddress(null)
            silentHomePreview = false
            if (!silentPreview) {
                _phase.value = ConnectionPhase.Failed(
                    address = address,
                    name = name,
                    title = "BLUETOOTH OFF",
                    reason = "Turn on Bluetooth and connect $name first, then tap RETRY.",
                )
            }
            return
        }
        val uuids = runCatching { device.uuids?.map { it.uuid.toString() }.orEmpty() }.getOrElse { emptyList() }

        val fastPairModel = deviceMonitor.readFastPairModelName(device)
        val catalogSpec = catalogRepo.findModel(name) ?: fastPairModel?.let { catalogRepo.findModel(it) }
        val fp = DeviceFingerprint(name = name, address = device.address, sdpUuids = uuids)
        val override = deviceMonitor.getDriverOverride(device.address)
        val resolvedFactory = if (override != null) {
            ProtocolRegistry.byFamily(override)
        } else {
            ProtocolRegistry.resolve(fp, catalogSpec)
        }
        val effectiveFamily = override ?: resolvedFactory?.family ?: DeviceIdentifier.identify(name, uuids, address).family

        val driver = resolvedFactory?.createDriver(name, catalogSpec)
        val spec = resolvedFactory?.transportSpec(fp, catalogSpec) ?: TransportSpec.None

        if (driver == null || spec is TransportSpec.None) {
            if (silentPreview) {
                silentHomePreview = false
                setActiveAddress(null)
                return
            }
            startUniversalFallbackSession(device, name, address, uuids, effectiveFamily, catalogSpec)
            return
        }

        if (!deviceMonitor.isDeviceConnectedByAddress(address)) {
            setActiveAddress(null)
            silentHomePreview = false
            if (!silentPreview) {
                _phase.value = ConnectionPhase.Failed(
                    address = address,
                    name = name,
                    title = "NOT CONNECTED",
                    reason = "$name is paired but not currently connected via Bluetooth. Take the earbuds out of the case or connect them in Android Bluetooth Settings, then tap RETRY.",
                )
            }
            return
        }
        deviceMonitor.markDeviceConnectedNow(address)

        hasVendorSplitBattery = false
        lastFastPairBattery = null
        lastFastPairUpdatedAtMs = 0L
        lastSystemBattery = deviceMonitor.readSystemBatterySnapshot(device)
        val skipSilentRfcomm = silentPreview && address.uppercase() in previewFailedAddresses
        if (skipSilentRfcomm) {
            if (effectiveFamily == DriverFamily.JABRA_GNP || effectiveFamily == DriverFamily.JABRA_GAIA) {
                publishLiveState(
                    combineDriverDisplayState(
                        driverState = EarbudState(
                            connected = true,
                            deviceName = name,
                            brand = catalogSpec?.brand ?: "Jabra",
                            modelName = catalogSpec?.modelName ?: name,
                            protocolName = "Fast Pair BLE",
                            formFactor = catalogSpec?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
                        ),
                        systemBattery = lastSystemBattery,
                        stickyError = null,
                        fastPairBattery = null,
                        hasVendorSplitBattery = false,
                    ),
                )
                startFastPairObservation(device, name, address)
            } else {
                setActiveAddress(null)
                silentHomePreview = false
            }
            return
        }

        android.util.Log.i(
            "OpenBudsLink",
            "${if (silentPreview) "Previewing" else "Connecting"} $name ($effectiveFamily): system battery single=${lastSystemBattery?.single ?: "N/A"} L=${lastSystemBattery?.left?.percent ?: "N/A"} R=${lastSystemBattery?.right?.percent ?: "N/A"} C=${lastSystemBattery?.case?.percent ?: "N/A"}",
        )
        if (!silentPreview) {
            _phase.value = ConnectionPhase.Connecting(address = address, name = name)
        }
        _linkError.value = null
        activeDriver = driver
        driverSyncJob = scope.launch {
            driver.state.collect { driverState ->
                val prev = lastDriverState
                if (driverState.battery.left.percent != null ||
                    driverState.battery.right.percent != null ||
                    driverState.battery.left.placement == BudPlacement.DISCONNECTED ||
                    driverState.battery.right.placement == BudPlacement.DISCONNECTED
                ) {
                    hasVendorSplitBattery = true
                }
                // Invalidate sticky Fast Pair BLE docking override when vendor reports a previously docked bud active again.
                val prevHadMissingBud = prev != null &&
                    (prev.battery.left.percent == null || prev.battery.right.percent == null)
                val nowHasBothBuds = driverState.battery.left.percent != null &&
                    driverState.battery.right.percent != null
                if (prevHadMissingBud && nowHasBothBuds && driverState.battery != prev.battery) {
                    lastFastPairBattery = null
                    lastFastPairUpdatedAtMs = 0L
                }
                lastDriverState = driverState
                publishLiveState(
                    combineDriverDisplayState(
                        driverState = driverState,
                        systemBattery = lastSystemBattery,
                        stickyError = _linkError.value,
                        fastPairBattery = freshFastPairBattery(),
                        hasVendorSplitBattery = hasVendorSplitBattery,
                    ),
                )
            }
        }
        // Only run Fast Pair BLE/RFCOMM enrichment for drivers whose vendor battery packet omits
        // per-bud charging/docking flags (e.g. Jabra GNP 12/02), avoiding cross-talk on OPOv1/Nothing/etc.
        if (effectiveFamily == DriverFamily.JABRA_GNP || effectiveFamily == DriverFamily.JABRA_GAIA) {
            startFastPairObservation(device, name, address)
        }

        val link = createTransport(device, spec) ?: run {
            cleanupSessionState()
            return
        }
        manualDisconnect = false
        transport = link
        connectionJob = scope.launch {
            try {
                android.util.Log.i("OpenBudsLink", "Connecting $name ($effectiveFamily) via $spec")
                try {
                    withTimeout(10_000L) { link.connect() }
                } catch (timeout: TimeoutCancellationException) {
                    throw IOException("Connection timed out", timeout)
                }
                writeMutex.withLock {
                    for (frame in driver.onConnect()) {
                        android.util.Log.d("OpenBudsLink", "TX onConnect (${frame.size}B): ${frame.take(48).joinToString("") { "%02x".format(it) }}")
                        link.write(frame)
                        delay(45)
                    }
                }
                if (!silentPreview) {
                    _phase.value = ConnectionPhase.Connected(address = address, isDemo = false)
                }
                var rxReceived = false
                val handshakeWatchdog = launch {
                    delay(4_000L)
                    if (!rxReceived) {
                        android.util.Log.w(
                            "OpenBudsLink",
                            "Handshake timeout (0 RX after 4s) for $name; clearing unverified controls",
                        )
                        driver.onHandshakeTimeout()
                    }
                }
                pollJob = launch {
                    while (isActive) {
                        delay(1_500)
                        val pollFrames = driver.onPoll()
                        if (pollFrames.isNotEmpty()) {
                            writeMutex.withLock {
                                for ((idx, pkt) in pollFrames.withIndex()) {
                                    runCatching { link.write(pkt) }
                                    if (idx < pollFrames.lastIndex) delay(30)
                                }
                            }
                        }
                    }
                }
                try {
                    link.reads().collect { chunk ->
                        if (!rxReceived) {
                            rxReceived = true
                            handshakeWatchdog.cancel()
                        }
                        android.util.Log.d("OpenBudsLink", "RX (${chunk.size}B): ${chunk.take(512).joinToString("") { "%02x".format(it) }}")
                        driver.onBytesReceived(chunk)
                        val pendingReplies = driver.drainPendingTx()
                        if (pendingReplies.isNotEmpty()) {
                            writeMutex.withLock {
                                for (reply in pendingReplies) {
                                    android.util.Log.d("OpenBudsLink", "TX reply (${reply.size}B): ${reply.take(48).joinToString("") { "%02x".format(it) }}")
                                    link.write(reply)
                                    delay(40)
                                }
                            }
                        }
                    }
                } finally {
                    handshakeWatchdog.cancel()
                }
                // Normal EOF on transport reads
                pollJob?.cancel()
                pollJob = null
                if (!manualDisconnect && isActive && activeAddress == address &&
                    (!silentHomePreview && _phase.value is ConnectionPhase.Connected || silentHomePreview)
                ) {
                    val audioDropNormalDisconnect = spec is TransportSpec.Rfcomm &&
                        !deviceMonitor.isAudioProfileConnected(address)
                    if (silentHomePreview) {
                        previewFailedAddresses += address.uppercase()
                        cleanupSessionState()
                        setActiveAddress(null)
                    } else if (audioDropNormalDisconnect || !deviceMonitor.isDeviceConnectedByAddress(address)) {
                        disconnect()
                    } else {
                        cleanupSessionState()
                        _phase.value = ConnectionPhase.Failed(
                            address = address,
                            name = name,
                            title = "CONNECTION LOST",
                            reason = "Bluetooth control channel closed by earbuds.",
                        )
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException && t !is TimeoutCancellationException) {
                    throw t
                }
                val err = if (t is TimeoutCancellationException) {
                    IOException("Connection timed out", t)
                } else {
                    t
                }
                pollJob?.cancel()
                pollJob = null
                link.close()
                if (manualDisconnect || !isActive || activeAddress != address) {
                    return@launch
                }
                android.util.Log.w("OpenBudsLink", "Connection error for $name: ${err.message}", err)
                val wasPreview = silentHomePreview
                val wasAlreadyOpen = !wasPreview && _phase.value is ConnectionPhase.Connected
                val audioDropNormalDisconnect = wasAlreadyOpen &&
                    spec is TransportSpec.Rfcomm &&
                    !deviceMonitor.isAudioProfileConnected(address)
                val btStillConnected = !audioDropNormalDisconnect && deviceMonitor.isDeviceConnectedByAddress(address)
                cleanupSessionState()
                if (wasPreview) {
                    previewFailedAddresses += address.uppercase()
                    setActiveAddress(null)
                    return@launch
                }
                if (wasAlreadyOpen && !btStillConnected) {
                    setActiveAddress(null)
                    _phase.value = ConnectionPhase.Idle
                    return@launch
                }
                if (!btStillConnected) {
                    setActiveAddress(null)
                    _phase.value = ConnectionPhase.Failed(
                        address = address,
                        name = name,
                        title = "NOT CONNECTED",
                        reason = "$name disconnected from Bluetooth.",
                    )
                    return@launch
                }
                val (pkg, appName) = vendorAppInfo(effectiveFamily)
                val reason = buildString {
                    append(err.message ?: "Could not open Bluetooth control channel")
                    if (appName != null) append(". If $appName is running in the background, force-stop it and retry.")
                }
                _phase.value = ConnectionPhase.Failed(
                    address = address,
                    name = name,
                    title = "CONNECTION BLOCKED",
                    reason = reason,
                    vendorPackage = pkg,
                    vendorAppName = appName,
                )
            } finally {
                pollJob?.cancel()
                pollJob = null
                if (transport === link) {
                    link.close()
                    transport = null
                }
            }
        }
    }

    private fun createTransport(device: BluetoothDevice, spec: TransportSpec): LinkTransport? = when (spec) {
        is TransportSpec.Rfcomm -> RfcommTransport(device, spec.uuids, spec.fallbackChannel, spec.preferInsecure)
        is TransportSpec.BleGatt -> BleGattTransport(
            context = context,
            device = device,
            serviceUuid = spec.serviceUuid,
            writeCharUuid = spec.writeCharUuid,
            notifyCharUuid = spec.notifyCharUuid,
            desiredMtu = spec.mtu,
        )
        TransportSpec.None -> null
    }

    private fun startUniversalFallbackSession(
        device: BluetoothDevice,
        name: String,
        address: String,
        uuids: List<String>,
        effectiveFamily: DriverFamily,
        catalogSpec: ModelSpec?,
    ) {
        if (!deviceMonitor.isDeviceConnectedByAddress(address)) {
            setActiveAddress(null)
            _phase.value = ConnectionPhase.Failed(
                address = address,
                name = name,
                title = "NOT CONNECTED",
                reason = "$name is paired but not currently connected via Bluetooth.",
            )
            return
        }
        val isProbe = effectiveFamily == DriverFamily.CHIPSET_PROBE
        val initialHints = DeviceIdentifier.fingerprintUuids(uuids)
        val initialSnapshot = deviceMonitor.readSystemBatterySnapshot(device)
        lastSystemBattery = initialSnapshot
        val catalogNote = catalogSpec?.let { spec ->
            " Catalog entry: ${spec.modelName} (${spec.chipset}; declared JSON features: ${spec.features.joinToString(", ")})."
        }.orEmpty()
        _probeReport.value = ProbeReport(
            deviceName = name,
            sdpUuids = uuids,
            gattServiceUuids = emptyList(),
            chipsetHints = initialHints,
            notes = if (isProbe) {
                "ODM chipset probe mode (JieLi/Bluetrum/Airoha). Run GATT Probe on the Device tab to inspect chipset UUIDs.$catalogNote"
            } else {
                ""
            },
        )
        publishLiveState(
            combineDriverDisplayState(
                EarbudState(
                    connected = true,
                    deviceName = name,
                    brand = catalogSpec?.brand ?: when {
                        isProbe && DeviceIdentifier.isBoatName(name) -> "boAt"
                        isProbe -> "Chipset Probe"
                        else -> "Universal Bluetooth"
                    },
                    modelName = catalogSpec?.modelName ?: name,
                    protocolName = if (isProbe) "Universal + Chipset Probe" else "Android Standard",
                    formFactor = catalogSpec?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
                    accentHex = catalogSpec?.ui?.accentHex,
                    capabilities = DeviceCapabilities(hasFindMyBuds = false),
                ),
                initialSnapshot,
            ),
        )
        _phase.value = ConnectionPhase.Connected(address = address, isDemo = false)
        if (uuids.any { it.equals(DeviceIdentifier.FAST_PAIR_UUID, ignoreCase = true) }) {
            fastPairJob = scope.launch {
                fastPairMonitor.observe(
                    device = device,
                    onBattery = { split ->
                        updateLiveState { st ->
                            val fallbackSingle = st.battery.single.percent ?: split.single.percent
                            st.copy(battery = split.copy(single = BatteryUnit(fallbackSingle)))
                        }
                    },
                    onModelId = { modelId ->
                        updateLiveState { st ->
                            if (st.modelName == name) st.copy(modelName = "$name (FP $modelId)") else st
                        }
                    },
                )
            }
        }
        if (isProbe) runReadOnlyProbe()
    }

    /** Virtual Demo Mode backed directly by [org.openbuds.protocol.demo.DemoDriver]. */
    fun startDemo(brandFamily: DriverFamily = DriverFamily.NOTHING_CMF) =
        launchDemoDriver(org.openbuds.protocol.demo.DemoDriver.forFamily(brandFamily))

    /** Opens any catalog JSON model in interactive Demo Mode via [org.openbuds.protocol.demo.DemoDriver]. */
    fun startCatalogDemo(spec: ModelSpec) =
        launchDemoDriver(org.openbuds.protocol.demo.DemoDriver.forCatalogModel(spec))

    private fun launchDemoDriver(demoDriver: org.openbuds.protocol.demo.DemoDriver) {
        disconnect()
        _isDemoMode.value = true
        activeDriver = demoDriver
        _phase.value = ConnectionPhase.Connected(address = "DEMO", isDemo = true)
        driverSyncJob = scope.launch {
            demoDriver.state.collect { _state.value = it }
        }
    }

    /**
     * Executes [action] directly if a live driver transport is open; otherwise silently connects to
     * [address] (if connected over Bluetooth), waits briefly for handshake readiness, sends [action],
     * and notifies [onFinished] (used by home screen widget actions via `goAsync()`).
     */
    fun dispatchWidgetAction(
        address: String?,
        action: ProtocolAction,
        onFinished: (executed: Boolean) -> Unit,
    ) {
        if (_state.value.connected && activeDriver != null && transport != null) {
            onFinished(sendAction(action))
            return
        }
        val targetAddr = address?.takeIf { deviceMonitor.isDeviceConnectedByAddress(it) } ?: run {
            onFinished(false)
            return
        }
        scope.launch {
            if (!silentHomePreview || !activeAddress.equals(targetAddr, ignoreCase = true) || connectionJob?.isActive != true) {
                previewFailedAddresses.remove(targetAddr.uppercase())
                connectInternal(address = targetAddr, silentPreview = true)
            }
            var waitedMs = 0L
            while (waitedMs < 3_000L) {
                if (_state.value.connected && activeDriver != null && transport != null &&
                    (_state.value.capabilities.hasAnc || _state.value.capabilities.hasTransparency || waitedMs >= 900L)
                ) {
                    break
                }
                delay(120L)
                waitedMs += 120L
            }
            val dispatched = if (_state.value.connected && activeDriver != null && transport != null) {
                sendAction(action)
            } else {
                false
            }
            if (dispatched) delay(280L)
            onFinished(dispatched)
        }
    }

    fun sendAction(action: ProtocolAction): Boolean {
        val driver = activeDriver ?: return false
        val frames = driver.buildCommand(action)
        if (_isDemoMode.value) return frames.isNotEmpty()
        val link = transport ?: return false
        if (frames.isEmpty()) return false
        scope.launch {
            runCatching {
                writeMutex.withLock {
                    for (f in frames) {
                        android.util.Log.d("OpenBudsLink", "TX action (${f.size}B): ${f.take(48).joinToString("") { "%02x".format(it) }}")
                        link.write(f)
                        delay(40)
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
                val msg = err.message ?: "Bluetooth write failed"
                _linkError.value = msg
                _state.update { it.copy(lastError = msg) }
                return@launch
            }
            val key = action::class.java
            readBackJobs.remove(key)?.cancel()
            readBackJobs[key] = scope.launch {
                delay(600)
                val readBacks = driver.buildReadBack(action)
                if (readBacks.isNotEmpty()) {
                    runCatching {
                        writeMutex.withLock {
                            for (rb in readBacks) {
                                link.write(rb)
                                delay(40)
                            }
                        }
                    }
                }
            }
        }
        return true
    }

    fun runReadOnlyProbe() {
        val addr = activeAddress ?: return
        val device = deviceMonitor.adapter?.getRemoteDevice(addr) ?: return
        probeJob?.cancel()
        probeJob = scope.launch {
            _isProbing.value = true
            try {
                val result = probe.inspect(device)
                _probeReport.value = result
                val bas = result.basBatteryPercent
                if (bas != null && activeDriver == null) {
                    updateLiveState { it.copy(battery = it.battery.copy(single = BatteryUnit(bas))) }
                }
            } finally {
                _isProbing.value = false
            }
        }
    }

    private fun freshFastPairBattery(): BatteryStatus? {
        val fp = lastFastPairBattery ?: return null
        val ageMs = SystemClock.elapsedRealtime() - lastFastPairUpdatedAtMs
        if (ageMs > FAST_PAIR_TTL_MS) {
            lastFastPairBattery = null
            return null
        }
        return fp
    }

    private fun hasScanPermission(): Boolean = if (Build.VERSION.SDK_INT >= 31) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    private fun startFastPairObservation(
        device: BluetoothDevice,
        name: String,
        address: String,
    ) {
        fastPairJob?.cancel()
        fastPairJob = scope.launch {
            val onFastPairBattery: (BatteryStatus) -> Unit = { fpBatt ->
                lastFastPairBattery = fpBatt
                lastFastPairUpdatedAtMs = SystemClock.elapsedRealtime()
                val driverSnapshot = lastDriverState
                if (driverSnapshot != null) {
                    publishLiveState(
                        combineDriverDisplayState(
                            driverState = driverSnapshot,
                            systemBattery = lastSystemBattery,
                            stickyError = _linkError.value,
                            fastPairBattery = fpBatt,
                            hasVendorSplitBattery = hasVendorSplitBattery,
                        ),
                    )
                } else if (activeDriver == null && _state.value.connected) {
                    publishLiveState(
                        combineDriverDisplayState(
                            driverState = _state.value,
                            systemBattery = lastSystemBattery,
                            stickyError = _linkError.value,
                            fastPairBattery = fpBatt,
                            hasVendorSplitBattery = false,
                        ),
                    )
                }
            }
            launch {
                fastPairMonitor.observe(device = device, onBattery = onFastPairBattery)
            }
            if (hasScanPermission()) {
                launch {
                    fastPairMonitor.observeBleBattery(
                        adapter = deviceMonitor.adapter,
                        targetAddress = address,
                        targetName = name,
                        currentReferenceBattery = {
                        val ds = lastDriverState?.battery
                        if (ds != null && (ds.left.percent != null || ds.right.percent != null || ds.case.percent != null || ds.single.percent != null)) {
                            ds
                        } else {
                            _state.value.battery
                        }
                    },
                        onBattery = onFastPairBattery,
                    )
                }
            }
        }
    }

    private fun publishLiveState(newState: EarbudState) {
        val addr = activeAddress
        val effective = if (!_isDemoMode.value && addr != null) {
            val display = deviceMonitor.resolveDisplayName(addr, newState.deviceName)
            if (display != newState.deviceName) newState.copy(deviceName = display) else newState
        } else {
            newState
        }
        _state.value = effective
        if (!_isDemoMode.value && addr != null && effective.connected) {
            _cachedDeviceStates.update { it + (addr.uppercase() to effective) }
            if (effective.protocolName != "System Battery") {
                deviceMonitor.saveKnownCapabilities(addr, effective.capabilities)
                deviceMonitor.saveLastNoiseMode(addr, effective.noiseMode)
            }
        }
    }

    private inline fun updateLiveState(transform: (EarbudState) -> EarbudState) {
        val addr = activeAddress
        var latest: EarbudState? = null
        _state.update { prev ->
            val raw = transform(prev)
            val effective = if (!_isDemoMode.value && addr != null) {
                val display = deviceMonitor.resolveDisplayName(addr, raw.deviceName)
                if (display != raw.deviceName) raw.copy(deviceName = display) else raw
            } else {
                raw
            }
            effective.also { latest = it }
        }
        val updated = latest
        if (!_isDemoMode.value && addr != null && updated != null && updated.connected) {
            _cachedDeviceStates.update { it + (addr.uppercase() to updated) }
            if (updated.protocolName != "System Battery") {
                deviceMonitor.saveKnownCapabilities(addr, updated.capabilities)
                deviceMonitor.saveLastNoiseMode(addr, updated.noiseMode)
            }
        }
    }

    init {
        scope.launch {
            deviceMonitor.pairedDevices.collect { items ->
                seedConnectedDeviceSnapshots(items)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun seedConnectedDeviceSnapshots(items: List<PairedEarbudItem>) {
        val adapter = deviceMonitor.adapter ?: return
        val connectedAddrs = items.filter { it.isConnected }.mapTo(HashSet()) { it.address.uppercase() }
        _cachedDeviceStates.update { current ->
            val pruned = current.filterKeys { it in connectedAddrs }.toMutableMap()
            for (item in items) {
                if (!item.isConnected) continue
                val key = item.address.uppercase()
                val existing = pruned[key]
                // Preserve live or recently closed rich driver state; only seed when uncached or plain system snapshot.
                if (existing != null && existing.protocolName != "System Battery") continue
                val btDevice = runCatching { adapter.getRemoteDevice(item.address) }.getOrNull() ?: continue
                val snapshot = deviceMonitor.readSystemBatterySnapshot(btDevice)
                val fastPairModel = deviceMonitor.readFastPairModelName(btDevice)
                val catalogSpec = catalogRepo.findModel(item.hardwareName)
                    ?: catalogRepo.findModel(item.name)
                    ?: fastPairModel?.let { catalogRepo.findModel(it) }
                val knownCaps = deviceMonitor.loadKnownCapabilities(item.address)
                    ?: catalogSpec?.toCapabilities()
                    ?: DeviceCapabilities()
                val lastMode = deviceMonitor.loadLastNoiseMode(item.address) ?: NoiseMode.OFF
                val base = (existing ?: EarbudState(
                    connected = true,
                    deviceName = item.name,
                    modelName = catalogSpec?.modelName ?: item.hardwareName,
                    protocolName = "System Battery",
                    formFactor = catalogSpec?.ui?.formFactor ?: UiFormFactor.TWS_STEM_CASE,
                )).copy(
                    capabilities = knownCaps,
                    noiseMode = lastMode,
                )
                pruned[key] = combineDriverDisplayState(
                    driverState = base,
                    systemBattery = snapshot,
                    stickyError = null,
                    fastPairBattery = null,
                    hasVendorSplitBattery = false,
                )
            }
            pruned
        }
    }

    private fun cleanupSessionState() {
        silentHomePreview = false
        pollJob?.cancel()
        pollJob = null
        driverSyncJob?.cancel()
        driverSyncJob = null
        fastPairJob?.cancel()
        fastPairJob = null
        readBackJobs.values.forEach { it.cancel() }
        readBackJobs.clear()
        fastPairMonitor.close()
        transport?.close()
        transport = null
        activeDriver = null
        lastDriverState = null
        lastSystemBattery = null
        lastFastPairBattery = null
        lastFastPairUpdatedAtMs = 0L
        hasVendorSplitBattery = false
        _linkError.value = null
        _state.value = EarbudState()
    }

    fun disconnect() {
        manualDisconnect = true
        probeJob?.cancel()
        probeJob = null
        _isProbing.value = false
        fastPairJob?.cancel()
        fastPairJob = null
        connectionJob?.cancel()
        connectionJob = null
        fastPairMonitor.close()
        cleanupSessionState()
        setActiveAddress(null)
        _probeReport.value = null
        _isDemoMode.value = false
        _phase.value = ConnectionPhase.Idle
    }

    fun shutdown() {
        disconnect()
        nearbyScanner.shutdown()
        deviceMonitor.unregister()
        scope.cancel()
    }

    private fun vendorAppInfo(family: DriverFamily): Pair<String?, String?> {
        val candidate = when (family) {
            DriverFamily.JABRA_GNP, DriverFamily.JABRA_GAIA -> "com.jabra.moments" to "Jabra Sound+"
            DriverFamily.NOTHING_CMF -> "com.nothing.smartcenter" to "Nothing X"
            DriverFamily.ONEPLUS_OPO -> "com.heytap.headset" to "HeyMelody"
            DriverFamily.SOUNDCORE -> "com.oceanwing.soundcore" to "Soundcore"
            DriverFamily.SONY_TANDEM -> "com.sony.songpal.mdr" to "Sony Sound Connect"
            DriverFamily.BOSE_BMAP -> "com.bose.bosemusic" to "Bose"
            DriverFamily.SAMSUNG_BUDS -> "com.samsung.android.app.watchmanager" to "Galaxy Wearable"
            DriverFamily.SENNHEISER_GAIA -> "com.sennheiser.control" to "Sennheiser Smart Control"
            DriverFamily.JBL_HAA -> "jbl.stc.com" to "JBL Headphones"
            DriverFamily.APPLE_AAP -> "com.apple.bnd" to "Beats"
            DriverFamily.BLUETRUM_ABMATE -> "com.noise.audio" to "Noise Audio"
            DriverFamily.BOAT_BES, DriverFamily.CHIPSET_PROBE -> "com.boAt.hearables" to "boAt Hearables"
            DriverFamily.UNIVERSAL_ONLY -> return null to null
        }
        val installed = runCatching {
            context.packageManager.getPackageInfo(candidate.first, 0)
            true
        }.getOrDefault(false)
        return if (installed) candidate else null to null
    }

    companion object {
        private const val FAST_PAIR_TTL_MS = 12_000L
    }
}

/**
 * Merges Android Fast Pair L/R/Case metadata, live Fast Pair stream/BLE docking updates,
 * and HFP system battery into [driverState], preserving sticky link errors.
 *
 * When [hasVendorSplitBattery] is true, vendor-reported `null` (docked/absent bud) is preserved
 * instead of being overwritten by stale connect-time [systemBattery] metadata.
 * When [fastPairBattery] reports a bud as docked (`percent == null` while the sibling bud is active)
 * or actively charging (`charging == true`), it overrides cached vendor percentages (such as
 * Jabra GNP `12/02` caching both buds while one is docked in the closed case).
 */
internal fun combineDriverDisplayState(
    driverState: EarbudState,
    systemBattery: SystemBatterySnapshot?,
    stickyError: String? = null,
    fastPairBattery: BatteryStatus? = null,
    hasVendorSplitBattery: Boolean = false,
): EarbudState {
    val withError = if (stickyError != null && driverState.lastError == null) {
        driverState.copy(lastError = stickyError)
    } else {
        driverState
    }
    if (systemBattery == null && fastPairBattery == null) return withError

    val current = withError.battery
    val sysLeft = systemBattery?.left?.percent
    val sysRight = systemBattery?.right?.percent
    val sysCase = systemBattery?.case?.percent
    val allowSysLrFallback = !hasVendorSplitBattery &&
        current.left.placement != BudPlacement.DISCONNECTED &&
        current.right.placement != BudPlacement.DISCONNECTED
    var mergedLeft = if (allowSysLrFallback && current.left.percent == null && sysLeft != null && sysLeft in 0..100) {
        systemBattery.left
    } else {
        current.left
    }
    var mergedRight = if (allowSysLrFallback && current.right.percent == null && sysRight != null && sysRight in 0..100) {
        systemBattery.right
    } else {
        current.right
    }
    var mergedCase = if (current.case.percent == null && sysCase != null && sysCase in 0..100) {
        systemBattery.case
    } else {
        current.case
    }

    if (fastPairBattery != null) {
        val fpLeftDocked = fastPairBattery.left.charging ||
            (fastPairBattery.left.percent == null && fastPairBattery.right.percent != null)
        val fpRightDocked = fastPairBattery.right.charging ||
            (fastPairBattery.right.percent == null && fastPairBattery.left.percent != null)

        mergedLeft = when {
            fpLeftDocked -> fastPairBattery.left.copy(
                placement = if (fastPairBattery.left.charging) BudPlacement.IN_OPEN_CASE else BudPlacement.IN_CLOSED_CASE,
            )
            mergedLeft.percent == null && fastPairBattery.left.percent != null -> fastPairBattery.left
            fastPairBattery.left.charging -> mergedLeft.copy(charging = true, placement = BudPlacement.IN_OPEN_CASE)
            else -> mergedLeft
        }
        mergedRight = when {
            fpRightDocked -> fastPairBattery.right.copy(
                placement = if (fastPairBattery.right.charging) BudPlacement.IN_OPEN_CASE else BudPlacement.IN_CLOSED_CASE,
            )
            mergedRight.percent == null && fastPairBattery.right.percent != null -> fastPairBattery.right
            fastPairBattery.right.charging -> mergedRight.copy(charging = true, placement = BudPlacement.IN_OPEN_CASE)
            else -> mergedRight
        }
        mergedCase = when {
            mergedCase.percent == null && fastPairBattery.case.percent != null -> fastPairBattery.case
            fastPairBattery.case.charging -> mergedCase.copy(charging = true)
            else -> mergedCase
        }
    }

    val hasIndivBattery = mergedLeft.percent != null || mergedRight.percent != null
    val validSingle = systemBattery?.single?.takeIf { it in 0..100 }
    val mergedSingle = if (!hasIndivBattery && current.single.percent == null && validSingle != null) {
        BatteryUnit(validSingle)
    } else {
        current.single
    }
    val mergedBattery = BatteryStatus(
        left = mergedLeft,
        right = mergedRight,
        case = mergedCase,
        single = mergedSingle,
    )
    return if (mergedBattery == current) withError else withError.copy(battery = mergedBattery)
}

internal fun combineDriverDisplayState(
    driverState: EarbudState,
    systemBatteryPercent: Int?,
    stickyError: String? = null,
): EarbudState = combineDriverDisplayState(
    driverState = driverState,
    systemBattery = systemBatteryPercent?.takeIf { it in 0..100 }?.let { SystemBatterySnapshot(single = it) },
    stickyError = stickyError,
)
