// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.openbuds.app.bluetooth.ConnectionPhase
import org.openbuds.app.service.BluetoothAutoLaunchReceiver
import org.openbuds.app.service.EarbudsService
import org.openbuds.app.ui.DeviceTab
import org.openbuds.app.ui.MainViewModel
import org.openbuds.app.ui.components.DeviceBottomNavBar
import org.openbuds.app.ui.components.rememberNothingSurfaceTokens
import org.openbuds.app.ui.screens.ConnectScreen
import org.openbuds.app.ui.screens.ControlsScreen
import org.openbuds.app.ui.screens.HomeScreen
import org.openbuds.app.ui.screens.PreferencesScreen
import org.openbuds.app.ui.screens.SoundScreen
import org.openbuds.app.ui.theme.LocalPalette
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.UiFormFactor

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var hasPermissionState = mutableStateOf(false)
    private var homeFocusAddressState = mutableStateOf<String?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasPermissionState.value = hasAllBtPermissions()
        if (checkConnectPermission()) {
            viewModel.refreshPaired()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasPermissionState.value = hasAllBtPermissions()
        if (checkConnectPermission()) {
            viewModel.refreshPaired()
        }
        if (savedInstanceState == null && !hasAllBtPermissions()) {
            requestRequiredPermissions()
        }
        handleAutoLaunchIntent(intent)

        setContent {
            val darkTheme by viewModel.darkTheme.collectAsState()
            val hasPerm by hasPermissionState
            val homeFocusAddr by homeFocusAddressState

            LaunchedEffect(darkTheme) {
                val style = if (darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                if (Build.VERSION.SDK_INT >= 29) {
                    window.isNavigationBarContrastEnforced = false
                }
            }

            OpenBudsTheme(darkTheme = darkTheme) {
                OpenBudsRoot(
                    viewModel = viewModel,
                    hasBtPermission = hasPerm,
                    homeFocusAddress = homeFocusAddr,
                    onConsumeHomeFocus = { homeFocusAddressState.value = null },
                    darkTheme = darkTheme,
                    onToggleTheme = viewModel::setDarkTheme,
                    onRequestPermission = { requestRequiredPermissions() },
                    onOpenVendorSettings = { pkg ->
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", pkg, null)
                        }
                        runCatching { startActivity(intent) }
                    },
                    onStartService = {
                        if (checkConnectPermission()) {
                            runCatching { startForegroundService(Intent(this, EarbudsService::class.java)) }
                        }
                    },
                    onStopService = {
                        runCatching { stopService(Intent(this, EarbudsService::class.java)) }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutoLaunchIntent(intent)
    }

    private fun handleAutoLaunchIntent(intent: Intent?) {
        val focusAddr = intent?.getStringExtra(BluetoothAutoLaunchReceiver.EXTRA_FOCUS_HOME_ADDRESS)
        if (focusAddr != null) {
            intent.removeExtra(BluetoothAutoLaunchReceiver.EXTRA_FOCUS_HOME_ADDRESS)
            if (checkConnectPermission()) {
                viewModel.refreshPaired()
                viewModel.observeHomePreviewDevice(focusAddr)
            }
            homeFocusAddressState.value = focusAddr
            return
        }
        val addr = intent?.getStringExtra(BluetoothAutoLaunchReceiver.EXTRA_AUTO_CONNECT_ADDRESS) ?: return
        intent.removeExtra(BluetoothAutoLaunchReceiver.EXTRA_AUTO_CONNECT_ADDRESS)
        if (checkConnectPermission()) {
            viewModel.refreshPaired()
            viewModel.connectDevice(addr)
        }
    }

    override fun onResume() {
        super.onResume()
        hasPermissionState.value = hasAllBtPermissions()
        if (checkConnectPermission()) {
            viewModel.refreshPaired()
            viewModel.refreshActiveState()
        }
    }

    private fun checkConnectPermission(): Boolean = if (Build.VERSION.SDK_INT >= 31) {
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    private fun checkScanPermission(): Boolean = if (Build.VERSION.SDK_INT >= 31) {
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    private fun hasAllBtPermissions(): Boolean = checkConnectPermission() && checkScanPermission()

    private fun requestRequiredPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
        if (perms.isNotEmpty()) permissionLauncher.launch(perms)
    }
}

private enum class RootDestination {
    CONNECT,
    PREFERENCES,
    DEVICE,
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun OpenBudsRoot(
    viewModel: MainViewModel,
    hasBtPermission: Boolean,
    homeFocusAddress: String?,
    onConsumeHomeFocus: () -> Unit,
    darkTheme: Boolean,
    onToggleTheme: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
    onOpenVendorSettings: (String) -> Unit,
    onStartService: () -> Unit,
    onStopService: () -> Unit,
) {
    val pal = LocalPalette.current
    val type = LocalType.current
    val state by viewModel.state.collectAsState()
    val activeDeviceAddress by viewModel.activeDeviceAddress.collectAsState()
    val cachedDeviceStates by viewModel.cachedDeviceStates.collectAsState()
    val phase by viewModel.phase.collectAsState()
    val paired by viewModel.pairedDevices.collectAsState()
    val nearbyDevices by viewModel.nearbyDevices.collectAsState()
    val isScanningNearby by viewModel.isScanningNearby.collectAsState()
    val bluetoothEnabled by viewModel.bluetoothEnabled.collectAsState()
    val pairingState by viewModel.pairingState.collectAsState()
    val swEqEnabled by viewModel.softwareEqEnabled.collectAsState()
    val swEqGains by viewModel.softwareEqGains.collectAsState()
    val sleepTimerRemainingSec by viewModel.sleepTimerRemainingSec.collectAsState()
    val sleepTimerSelectedMin by viewModel.sleepTimerSelectedMin.collectAsState()
    val callSettings by viewModel.callSettings.collectAsState()
    val callActive by viewModel.callActive.collectAsState()
    val isRinging by viewModel.isRinging.collectAsState()
    val catalog by viewModel.catalog.collectAsState()
    val catalogSyncStatus by viewModel.catalogSyncStatus.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val autoSelectConnected by viewModel.autoSelectConnected.collectAsState()
    val keepBackgroundService by viewModel.keepBackgroundService.collectAsState()
    val autoOpenOnConnect by viewModel.autoOpenOnConnect.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsState()

    val isConnectedScreen = phase is ConnectionPhase.Connected
    val isLiveConnected = phase is ConnectionPhase.Connected && !(phase as ConnectionPhase.Connected).isDemo
    val haptic = LocalHapticFeedback.current
    var wasConnected by remember { mutableStateOf(isConnectedScreen) }
    var displayConnected by remember { mutableStateOf(isConnectedScreen) }
    var preferencesOpen by remember { mutableStateOf(false) }
    var isDisconnectingOutro by remember { mutableStateOf(false) }
    var skipDisconnectReverse by remember { mutableStateOf(false) }
    var skipNextDeviceIntroSpin by remember { mutableStateOf(false) }
    var keepHomeStageSettled by remember { mutableStateOf(false) }
    var lastConnectedState by remember { mutableStateOf<EarbudState?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, isLiveConnected, isConnectedScreen, keepBackgroundService) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP &&
                !isConnectedScreen &&
                (!keepBackgroundService || !viewModel.hasActiveWidgets())
            ) {
                viewModel.observeHomePreviewDevice(null)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isConnectedScreen, state) {
        if (isConnectedScreen) {
            lastConnectedState = state
        }
    }

    val finishDisconnectOutro: () -> Unit = {
        isDisconnectingOutro = false
        skipDisconnectReverse = false
        keepHomeStageSettled = false
        displayConnected = false
    }

    val onManualBackToDevices: () -> Unit = {
        skipDisconnectReverse = true
        isDisconnectingOutro = false
        keepHomeStageSettled = isLiveConnected
        displayConnected = false
        viewModel.returnToHome()
    }

    BackHandler(enabled = displayConnected) {
        if (isDisconnectingOutro) {
            finishDisconnectOutro()
        } else if (selectedTab != DeviceTab.DEVICE) {
            viewModel.selectTab(DeviceTab.DEVICE)
        } else {
            onManualBackToDevices()
        }
    }

    LaunchedEffect(isConnectedScreen) {
        if (isConnectedScreen) {
            isDisconnectingOutro = false
            skipDisconnectReverse = false
            displayConnected = true
            if (!wasConnected) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            viewModel.selectTab(DeviceTab.DEVICE)
        } else {
            val snap = lastConnectedState
            val supportsCaseReverse = snap != null &&
                snap.formFactor != UiFormFactor.OVER_EAR
            if (wasConnected && !skipDisconnectReverse && supportsCaseReverse) {
                viewModel.selectTab(DeviceTab.DEVICE)
                isDisconnectingOutro = true
            } else {
                finishDisconnectOutro()
            }
        }
        wasConnected = isConnectedScreen
    }

    LaunchedEffect(displayConnected) {
        if (!displayConnected) {
            skipNextDeviceIntroSpin = false
        } else {
            preferencesOpen = false
        }
    }

    LaunchedEffect(homeFocusAddress) {
        if (homeFocusAddress != null) {
            preferencesOpen = false
        }
    }

    BackHandler(enabled = preferencesOpen && !displayConnected) {
        preferencesOpen = false
    }

    val displayedState = if (isConnectedScreen) {
        state
    } else {
        (lastConnectedState ?: state).copy(connected = false)
    }

    LaunchedEffect(isLiveConnected, hasBtPermission, keepBackgroundService) {
        if (isLiveConnected && hasBtPermission && keepBackgroundService) {
            onStartService()
        } else {
            onStopService()
        }
    }

    val tokens = rememberNothingSurfaceTokens()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surface)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val rootDest = when {
            displayConnected -> RootDestination.DEVICE
            preferencesOpen -> RootDestination.PREFERENCES
            else -> RootDestination.CONNECT
        }
        SharedTransitionLayout(
            modifier = Modifier.fillMaxSize(),
        ) {
        AnimatedContent(
            targetState = rootDest,
            transitionSpec = {
                when {
                    targetState == RootDestination.PREFERENCES -> {
                        (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 4 } +
                            fadeIn(tween(260))) togetherWith
                            (slideOutHorizontally(tween(260)) { -it / 6 } + fadeOut(tween(180)))
                    }
                    initialState == RootDestination.PREFERENCES && targetState == RootDestination.CONNECT -> {
                        (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { -it / 6 } +
                            fadeIn(tween(240))) togetherWith
                            (slideOutHorizontally(tween(260)) { it / 4 } + fadeOut(tween(180)))
                    }
                    targetState == RootDestination.DEVICE -> {
                        fadeIn(tween(380, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(240, easing = FastOutSlowInEasing))
                    }
                    else -> {
                        fadeIn(tween(320, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(220, easing = FastOutSlowInEasing))
                    }
                }
            },
            label = "screen_nav",
            modifier = Modifier.fillMaxSize(),
        ) { dest ->
            val rootVisibilityScope = this@AnimatedContent
            if (dest == RootDestination.PREFERENCES) {
                PreferencesScreen(
                    darkTheme = darkTheme,
                    autoSelectConnected = autoSelectConnected,
                    keepBackgroundService = keepBackgroundService,
                    autoOpenOnConnect = autoOpenOnConnect,
                    callSettings = callSettings,
                    sleepTimerRemainingSec = sleepTimerRemainingSec,
                    sleepTimerSelectedMin = sleepTimerSelectedMin,
                    supportedModelCount = catalog.models.size,
                    supportsUpdateCheck = viewModel.supportsInAppUpdateCheck,
                    updateState = updateState,
                    onCheckForUpdates = viewModel::checkForAppUpdates,
                    onToggleTheme = onToggleTheme,
                    onToggleAutoSelect = viewModel::setAutoSelectConnected,
                    onToggleKeepBackgroundService = viewModel::setKeepBackgroundService,
                    onToggleAutoOpenOnConnect = viewModel::setAutoOpenOnConnect,
                    onUpdateCallSettings = viewModel::updateCallSettings,
                    onStartSleepTimer = viewModel::startSleepTimer,
                    onCancelSleepTimer = viewModel::cancelSleepTimer,
                    onBack = { preferencesOpen = false },
                )
            } else if (dest == RootDestination.CONNECT) {
                ConnectScreen(
                    pairedDevices = paired,
                    phase = phase,
                    cachedDeviceStates = cachedDeviceStates,
                    hasBtPermission = hasBtPermission,
                    onRequestPermission = onRequestPermission,
                    onRefresh = viewModel::refreshPaired,
                    onConnectDevice = { address ->
                        skipNextDeviceIntroSpin = paired.firstOrNull {
                            it.address.equals(address, ignoreCase = true)
                        }?.isConnected == true
                        viewModel.connectDevice(address)
                    },
                    onObserveHomeDevice = viewModel::observeHomePreviewDevice,
                    keepHomeStageSettled = keepHomeStageSettled,
                    onCancelConnect = viewModel::disconnect,
                    onOpenVendorAppSettings = onOpenVendorSettings,
                    onSetDriverOverride = viewModel::setDriverOverride,
                    onRenameDevice = viewModel::renameDevice,
                    onDisconnectAudio = viewModel::disconnectBluetoothAudio,
                    onUnpairDevice = viewModel::unpairDevice,
                    onStartDemo = { family ->
                        skipNextDeviceIntroSpin = false
                        viewModel.startDemo(family)
                    },
                    deviceCatalog = catalog,
                    catalogSyncStatus = catalogSyncStatus,
                    onImportCatalogJson = viewModel::importCatalogJson,
                    onResetCatalog = viewModel::resetCatalog,
                    onStartCatalogDemo = { spec ->
                        skipNextDeviceIntroSpin = false
                        viewModel.startCatalogDemo(spec)
                    },
                    nearbyDevices = nearbyDevices,
                    isScanningNearby = isScanningNearby,
                    bluetoothEnabled = bluetoothEnabled,
                    pairingState = pairingState,
                    onStartNearbyScan = viewModel::startNearbyScan,
                    onStopNearbyScan = viewModel::stopNearbyScan,
                    onPairNearbyDevice = viewModel::pairAndConnect,
                    onDismissPairingState = viewModel::dismissPairingState,
                    darkTheme = darkTheme,
                    onToggleTheme = onToggleTheme,
                    autoSelectConnected = autoSelectConnected,
                    initialSelectedKey = homeFocusAddress?.let { "dev:$it" },
                    onConsumeFocusKey = onConsumeHomeFocus,
                    onOpenPreferences = { preferencesOpen = true },
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = rootVisibilityScope,
                )
            } else {
                val tabCount = DeviceTab.entries.size
                val pagerState = rememberPagerState(
                    initialPage = selectedTab.ordinal,
                    pageCount = { tabCount },
                )

                LaunchedEffect(selectedTab) {
                    if (pagerState.currentPage != selectedTab.ordinal) {
                        pagerState.animateScrollToPage(
                            page = selectedTab.ordinal,
                            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = false,
                        beyondViewportPageCount = tabCount - 1,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        when (DeviceTab.entries[page]) {
                            DeviceTab.DEVICE -> {
                                val currentAddr = activeDeviceAddress ?: (phase as? ConnectionPhase.Connected)?.address
                                val currentPaired = currentAddr?.let { addr ->
                                    paired.firstOrNull { it.address.equals(addr, ignoreCase = true) }
                                }
                                HomeScreen(
                                    state = displayedState,
                                    onAction = viewModel::sendAction,
                                    onNavigateTab = viewModel::selectTabByIndex,
                                    onDisconnect = onManualBackToDevices,
                                    isRinging = isRinging,
                                    darkTheme = darkTheme,
                                    onToggleTheme = onToggleTheme,
                                    onFindStart = viewModel::startFindRing,
                                    onFindStop = viewModel::stopFindRing,
                                    activeDeviceAddress = currentAddr,
                                    activePairedItem = currentPaired,
                                    sleepTimerRemainingSec = sleepTimerRemainingSec,
                                    onRenameDevice = viewModel::renameDevice,
                                    onDisconnectAudio = viewModel::disconnectBluetoothAudio,
                                    onUnpairDevice = viewModel::unpairDevice,
                                    isDisconnecting = isDisconnectingOutro,
                                    onDisconnectAnimationFinished = finishDisconnectOutro,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = rootVisibilityScope,
                                    skipIntroSpin = skipNextDeviceIntroSpin,
                                )
                            }
                            DeviceTab.SOUND -> SoundScreen(
                                state = displayedState,
                                softwareEqEnabled = swEqEnabled,
                                softwareEqGains = swEqGains,
                                onToggleSoftwareEq = viewModel::toggleSoftwareEq,
                                onUpdateSoftwareBand = viewModel::updateSoftwareBand,
                                onAction = viewModel::sendAction,
                                sleepTimerRemainingSec = sleepTimerRemainingSec,
                                sleepTimerSelectedMin = sleepTimerSelectedMin,
                                onStartSleepTimer = viewModel::startSleepTimer,
                                onCancelSleepTimer = viewModel::cancelSleepTimer,
                            )
                            DeviceTab.CONTROLS -> ControlsScreen(
                                state = displayedState,
                                callSettings = callSettings,
                                callActive = callActive,
                                onAction = viewModel::sendAction,
                                onUpdateCallSettings = viewModel::updateCallSettings,
                                onDisconnect = onManualBackToDevices,
                            )
                        }
                    }

                    // Floating Nothing OS Capsule Bottom Navigation Bar (indicator tracks live swipe)
                    val swipePagePosition = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                        .coerceIn(0f, (tabCount - 1).toFloat())
                    DeviceBottomNavBar(
                        selectedTab = selectedTab,
                        onSelectTab = viewModel::selectTab,
                        pagePosition = swipePagePosition,
                        tokens = rememberNothingSurfaceTokens(),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        }
    }
}
