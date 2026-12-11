// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openbuds.app.BuildConfig
import org.openbuds.app.OpenBudsApp
import org.openbuds.app.bluetooth.ConnectionPhase
import org.openbuds.app.bluetooth.DeviceActionResult
import org.openbuds.app.bluetooth.NearbyDiscoveredDevice
import org.openbuds.app.bluetooth.PairedEarbudItem
import org.openbuds.app.bluetooth.PairingState
import org.openbuds.app.bluetooth.ProbeReport
import org.openbuds.app.data.CatalogSyncStatus
import org.openbuds.app.data.PlatformAppUpdateChecker
import org.openbuds.app.data.UpdateCheckState
import org.openbuds.app.service.CallAncSettings
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.ProtocolAction
import org.openbuds.protocol.catalog.DeviceCatalog
import org.openbuds.protocol.catalog.ModelSpec

/** Top-level destination tabs once a device session is open. */
enum class DeviceTab(val title: String) {
    DEVICE("DEVICE"),
    SOUND("SOUND"),
    CONTROLS("CONTROLS"),
}

/**
 * Unidirectional Data Flow state holder decoupling Compose screens from Android singletons.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OpenBudsApp

    val state: StateFlow<EarbudState> = app.connectionManager.state
    val activeDeviceAddress: StateFlow<String?> = app.connectionManager.activeDeviceAddress
    val cachedDeviceStates: StateFlow<Map<String, EarbudState>> = app.connectionManager.cachedDeviceStates
    val phase: StateFlow<ConnectionPhase> = app.connectionManager.phase
    val pairedDevices: StateFlow<List<PairedEarbudItem>> = app.connectionManager.pairedDevices
    val nearbyDevices: StateFlow<List<NearbyDiscoveredDevice>> = app.connectionManager.nearbyDevices
    val isScanningNearby: StateFlow<Boolean> = app.connectionManager.isScanningNearby
    val bluetoothEnabled: StateFlow<Boolean> = app.connectionManager.bluetoothEnabled
    val pairingState: StateFlow<PairingState> = app.connectionManager.pairingState
    val probeReport: StateFlow<ProbeReport?> = app.connectionManager.probeReport
    val isProbing: StateFlow<Boolean> = app.connectionManager.isProbing

    val catalog: StateFlow<DeviceCatalog> = app.catalogRepo.catalog
    val catalogSyncStatus: StateFlow<CatalogSyncStatus> = app.catalogRepo.syncStatus

    val softwareEqEnabled: StateFlow<Boolean> = app.softwareEq.enabled
    val softwareEqGains: StateFlow<List<Float>> = app.softwareEq.gainsDb
    val sleepTimerRemainingSec: StateFlow<Int?> = app.sleepTimer.remainingSeconds
    val sleepTimerSelectedMin: StateFlow<Int?> = app.sleepTimer.selectedMinutes
    val callSettings: StateFlow<CallAncSettings> = app.callAutomator.settings
    val callActive: StateFlow<Boolean> = app.callAutomator.callActive
    val darkTheme: StateFlow<Boolean> = app.userPrefs.darkTheme
    val autoSelectConnected: StateFlow<Boolean> = app.userPrefs.autoSelectConnected
    val keepBackgroundService: StateFlow<Boolean> = app.userPrefs.keepBackgroundService
    val autoOpenOnConnect: StateFlow<Boolean> = app.userPrefs.autoOpenOnConnect

    private val _hardwareRinging = MutableStateFlow(false)
    val isRinging: StateFlow<Boolean> = combine(app.findPlayer.isRinging, _hardwareRinging) { phone, hw ->
        phone || hw
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _selectedTab = MutableStateFlow(DeviceTab.DEVICE)
    val selectedTab: StateFlow<DeviceTab> = _selectedTab.asStateFlow()

    val supportsInAppUpdateCheck: Boolean = PlatformAppUpdateChecker.isSupported

    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    fun checkForAppUpdates() {
        if (!supportsInAppUpdateCheck) return
        if (_updateState.value is UpdateCheckState.Checking) return
        viewModelScope.launch {
            _updateState.value = UpdateCheckState.Checking
            _updateState.value = PlatformAppUpdateChecker.checkLatest(BuildConfig.VERSION_NAME)
        }
    }

    fun selectTab(tab: DeviceTab) {
        _selectedTab.value = tab
    }

    fun selectTabByIndex(index: Int) {
        _selectedTab.value = DeviceTab.entries.getOrElse(index) { DeviceTab.DEVICE }
    }

    fun setDarkTheme(enabled: Boolean) = app.userPrefs.setDarkTheme(enabled)

    fun setAutoSelectConnected(enabled: Boolean) = app.userPrefs.setAutoSelectConnected(enabled)

    fun setKeepBackgroundService(enabled: Boolean) = app.userPrefs.setKeepBackgroundService(enabled)

    fun setAutoOpenOnConnect(enabled: Boolean) = app.userPrefs.setAutoOpenOnConnect(enabled)

    fun refreshPaired() {
        app.connectionManager.queryConnectedAudioProfiles()
        app.connectionManager.refreshPairedDevices()
    }

    fun refreshActiveState() = app.connectionManager.refreshActiveState()

    fun startNearbyScan() = app.connectionManager.startNearbyScan()

    fun stopNearbyScan() = app.connectionManager.stopNearbyScan()

    fun pairAndConnect(address: String) = app.connectionManager.pairAndConnectDevice(address)

    fun dismissPairingState() = app.connectionManager.dismissPairingState()

    fun observeHomePreviewDevice(address: String?) = app.connectionManager.observeHomePreviewDevice(address)

    fun hasActiveWidgets(): Boolean = app.widgetUpdater.hasActiveWidgets()

    fun connectDevice(address: String) = app.connectionManager.connectDevice(address)

    fun returnToHome() {
        _hardwareRinging.value = false
        app.findPlayer.stop()
        app.connectionManager.returnToHome()
        _selectedTab.value = DeviceTab.DEVICE
    }

    fun disconnect() {
        _hardwareRinging.value = false
        app.findPlayer.stop()
        app.connectionManager.disconnect()
        _selectedTab.value = DeviceTab.DEVICE
    }

    fun setDriverOverride(address: String, family: DriverFamily?) =
        app.connectionManager.setDriverOverride(address, family)

    fun renameDevice(address: String, newName: String): DeviceActionResult =
        app.connectionManager.renameDevice(address, newName)

    fun disconnectBluetoothAudio(address: String, onComplete: (DeviceActionResult) -> Unit) =
        app.connectionManager.disconnectBluetoothAudio(address, onComplete)

    fun unpairDevice(address: String): DeviceActionResult =
        app.connectionManager.unpairDevice(address)

    fun startSleepTimer(minutes: Int) = app.sleepTimer.start(minutes)

    fun cancelSleepTimer() = app.sleepTimer.cancel()

    fun startDemo(family: DriverFamily) = app.connectionManager.startDemo(family)

    fun startCatalogDemo(spec: ModelSpec) = app.connectionManager.startCatalogDemo(spec)

    fun sendAction(action: ProtocolAction) = app.connectionManager.sendAction(action)

    fun clearLastError() = app.connectionManager.clearLastError()

    fun runProbe() = app.connectionManager.runReadOnlyProbe()

    fun toggleSoftwareEq(enabled: Boolean) = app.softwareEq.setEnabled(enabled)

    fun updateSoftwareBand(idx: Int, db: Float) = app.softwareEq.updateBand(idx, db)

    fun updateCallSettings(update: (CallAncSettings) -> CallAncSettings) =
        app.callAutomator.updateSettings(update)

    fun simulateCall(active: Boolean) = app.callAutomator.simulateCallForTest(active)

    fun startFindRing(left: Boolean, right: Boolean) {
        if (state.value.capabilities.hasFindMyBuds) {
            app.findPlayer.stop()
            val dispatched = app.connectionManager.sendAction(ProtocolAction.RingEarbuds(left = left, right = right))
            if (dispatched) {
                _hardwareRinging.value = left || right
            } else {
                _hardwareRinging.value = false
                app.findPlayer.start(left, right)
            }
        } else {
            _hardwareRinging.value = false
            app.findPlayer.start(left, right)
        }
    }

    fun stopFindRing() {
        if (_hardwareRinging.value || state.value.capabilities.hasFindMyBuds) {
            _hardwareRinging.value = false
            app.connectionManager.sendAction(ProtocolAction.RingEarbuds(left = false, right = false))
        }
        app.findPlayer.stop()
    }

    fun importCatalogJson(rawJson: String) {
        viewModelScope.launch { app.catalogRepo.applyJsonPayloadAsync(rawJson) }
    }

    fun resetCatalog() {
        viewModelScope.launch { app.catalogRepo.resetToBundledAsync() }
    }
}
