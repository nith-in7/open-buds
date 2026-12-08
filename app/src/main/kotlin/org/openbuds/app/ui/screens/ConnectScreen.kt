// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.openbuds.app.bluetooth.ConnectionPhase
import org.openbuds.app.bluetooth.DeviceActionResult
import org.openbuds.app.bluetooth.NearbyDiscoveredDevice
import org.openbuds.app.bluetooth.PairedEarbudItem
import org.openbuds.app.bluetooth.PairingState
import org.openbuds.app.data.CatalogSyncStatus
import org.openbuds.app.ui.components.ChipButton
import org.openbuds.app.ui.components.ConnectSurfaceTokens
import org.openbuds.app.ui.components.DeviceManageSheet
import org.openbuds.app.ui.components.DotMatrixBackdrop
import org.openbuds.app.ui.components.DriverPickerSheet
import org.openbuds.app.ui.components.HeroArtworkKind
import org.openbuds.app.ui.components.rememberConnectSurfaceTokens
import org.openbuds.app.ui.components.rememberNothingHaptics
import org.openbuds.app.ui.components.rememberNothingSurfaceTokens
import org.openbuds.app.ui.motion.HandshakeBeatBars
import org.openbuds.app.ui.motion.HeroCardBoundsTransform
import org.openbuds.app.ui.motion.NothingCaseOpenStage
import org.openbuds.app.ui.motion.NothingNeckbandStage
import org.openbuds.app.ui.motion.NothingStaggeredEntrance
import org.openbuds.app.ui.motion.resolveDockState
import org.openbuds.app.ui.theme.DotoFont
import org.openbuds.app.ui.theme.LocalType
import org.openbuds.app.ui.theme.MonoFont
import org.openbuds.app.ui.theme.OpenBudsTheme
import org.openbuds.app.ui.theme.SansFont
import org.openbuds.protocol.DriverFamily
import org.openbuds.protocol.EarbudState
import org.openbuds.protocol.UiFormFactor
import org.openbuds.protocol.catalog.DeviceCatalog
import org.openbuds.protocol.catalog.ModelSpec

private val BentoEase = CubicBezierEasing(0.2f, 0f, 0f, 1f)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
@Composable
fun ConnectScreen(
    pairedDevices: List<PairedEarbudItem>,
    phase: ConnectionPhase,
    cachedDeviceStates: Map<String, EarbudState> = emptyMap(),
    hasBtPermission: Boolean,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onConnectDevice: (String) -> Unit,
    onObserveHomeDevice: (String?) -> Unit = {},
    keepHomeStageSettled: Boolean = false,
    onCancelConnect: () -> Unit,
    onOpenVendorAppSettings: (String) -> Unit,
    onSetDriverOverride: (String, DriverFamily?) -> Unit,
    onRenameDevice: (String, String) -> DeviceActionResult = { _, _ -> DeviceActionResult(false, "Unavailable") },
    onDisconnectAudio: (String, (DeviceActionResult) -> Unit) -> Unit = { _, cb -> cb(DeviceActionResult(false, "Unavailable")) },
    onUnpairDevice: (String) -> DeviceActionResult = { DeviceActionResult(false, "Unavailable") },
    onStartDemo: (DriverFamily) -> Unit,
    deviceCatalog: DeviceCatalog = DeviceCatalog(),
    catalogSyncStatus: CatalogSyncStatus = CatalogSyncStatus(),
    onImportCatalogJson: (String) -> Unit = {},
    onResetCatalog: () -> Unit = {},
    onStartCatalogDemo: (ModelSpec) -> Unit = {},
    nearbyDevices: List<NearbyDiscoveredDevice> = emptyList(),
    isScanningNearby: Boolean = false,
    bluetoothEnabled: Boolean = true,
    pairingState: PairingState = PairingState.Idle,
    onStartNearbyScan: () -> Unit = {},
    onStopNearbyScan: () -> Unit = {},
    onPairNearbyDevice: (String) -> Unit = {},
    onDismissPairingState: () -> Unit = {},
    darkTheme: Boolean = true,
    onToggleTheme: (Boolean) -> Unit = {},
    autoSelectConnected: Boolean = true,
    onOpenPreferences: () -> Unit = {},
    initialSelectedKey: String? = null,
    onConsumeFocusKey: () -> Unit = {},
    initialScannerOpen: Boolean = false,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: androidx.compose.animation.AnimatedVisibilityScope? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val haptics = rememberNothingHaptics()
    val scope = rememberCoroutineScope()
    val tokens = rememberConnectSurfaceTokens()
    val type = LocalType.current

    // Keep Hardware Bay strictly focused on audio headsets, collapsing watches/mice below.
    val audioDevices = remember(pairedDevices) {
        val audio = pairedDevices.filter { it.isAudioDevice }
        audio.filter { it.isConnected } + audio.filter { !it.isConnected }
    }
    val nonAudioDevices = remember(pairedDevices) {
        pairedDevices.filter { !it.isAudioDevice }
    }

    val defaultSelectedAddress = remember(audioDevices, pairedDevices, phase, initialSelectedKey) {
        when (phase) {
            is ConnectionPhase.Connecting -> phase.address
            is ConnectionPhase.Failed -> phase.address
            else -> initialSelectedKey?.removePrefix("dev:")?.takeIf { addr ->
                pairedDevices.any { it.address == addr }
            } ?: audioDevices.firstOrNull { it.isConnected }?.address
                ?: audioDevices.firstOrNull()?.address
        }
    }

    var selectedAddress by remember { mutableStateOf(defaultSelectedAddress) }
    var userManuallySelectedTile by remember { mutableStateOf(false) }
    var previousConnectedAddresses by remember {
        mutableStateOf(
            audioDevices.filter { it.isConnected }.map { it.address.uppercase() }.toSet(),
        )
    }
    var dismissedFailureAddress by remember(phase) { mutableStateOf<String?>(null) }
    var driverPickerTarget by remember { mutableStateOf<PairedEarbudItem?>(null) }
    var manageTargetAddress by remember { mutableStateOf<String?>(null) }
    var showNonAudioDrawer by remember { mutableStateOf(false) }
    var scannerOpen by remember { mutableStateOf(initialScannerOpen) }

    // Keep selection synced to MRU/connected audio, while preserving manual tile browsing until a new BT connect.
    LaunchedEffect(audioDevices, pairedDevices, phase, autoSelectConnected) {
        val currentConnectedAddrs = audioDevices.filter { it.isConnected }.map { it.address.uppercase() }.toSet()
        val newlyConnected = audioDevices.firstOrNull {
            it.isConnected && it.address.uppercase() !in previousConnectedAddresses
        }
        val forced = when (phase) {
            is ConnectionPhase.Connecting -> phase.address
            is ConnectionPhase.Failed -> phase.address
            else -> null
        }
        if (forced != null && pairedDevices.any { it.address == forced }) {
            selectedAddress = forced
        } else if (autoSelectConnected && newlyConnected != null) {
            userManuallySelectedTile = false
            selectedAddress = newlyConnected.address
        } else if (!userManuallySelectedTile && initialSelectedKey == null) {
            selectedAddress = audioDevices.firstOrNull { it.isConnected }?.address
                ?: audioDevices.firstOrNull()?.address
        } else if (selectedAddress == null || pairedDevices.none { it.address == selectedAddress }) {
            userManuallySelectedTile = false
            selectedAddress = audioDevices.firstOrNull { it.isConnected }?.address
                ?: audioDevices.firstOrNull()?.address
        }
        previousConnectedAddresses = currentConnectedAddrs
    }

    LaunchedEffect(scannerOpen, hasBtPermission, bluetoothEnabled, pairingState) {
        if (
            scannerOpen &&
            hasBtPermission &&
            bluetoothEnabled &&
            pairingState !is PairingState.Pairing &&
            pairingState !is PairingState.Failed
        ) {
            onStartNearbyScan()
        } else if (!scannerOpen) {
            onStopNearbyScan()
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopNearbyScan() }
    }

    val activeDevice = remember(selectedAddress, pairedDevices, audioDevices) {
        pairedDevices.firstOrNull { it.address == selectedAddress } ?: audioDevices.firstOrNull()
    }

    LaunchedEffect(activeDevice?.address, activeDevice?.isConnected, phase, hasBtPermission) {
        if (hasBtPermission && activeDevice != null && activeDevice.isConnected && phase is ConnectionPhase.Idle) {
            onObserveHomeDevice(activeDevice.address)
        } else if (activeDevice == null || !activeDevice.isConnected) {
            onObserveHomeDevice(null)
        }
    }
    val gridDevices = remember(audioDevices, activeDevice) {
        if (activeDevice == null) emptyList()
        else audioDevices.filter { it.address != activeDevice.address }
    }

    val scrollState = rememberScrollState()
    val refreshRotation = remember { Animatable(0f) }

    LaunchedEffect(initialSelectedKey, pairedDevices) {
        val targetAddr = initialSelectedKey?.removePrefix("dev:") ?: return@LaunchedEffect
        val matched = pairedDevices.firstOrNull { it.address.equals(targetAddr, ignoreCase = true) }
        if (matched != null) {
            userManuallySelectedTile = false
            selectedAddress = matched.address
            scrollState.animateScrollTo(0)
            onConsumeFocusKey()
        }
    }

    LaunchedEffect(audioDevices, autoSelectConnected) {
        val hasConnectedAudio = audioDevices.any { it.isConnected }
        if (autoSelectConnected && hasConnectedAudio && !userManuallySelectedTile) {
            scrollState.animateScrollTo(0)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "OPENBUDS",
                    fontFamily = DotoFont,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    letterSpacing = 2.sp,
                    color = tokens.onSurface,
                    modifier = Modifier.weight(1f),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = {
                            haptics.click()
                            onOpenPreferences()
                        },
                        shape = CircleShape,
                        color = if (tokens.isDark) tokens.surfaceHigh else tokens.surfaceContainer,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Preferences & appearance",
                                tint = tokens.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            haptics.click()
                            scope.launch {
                                refreshRotation.snapTo(0f)
                                refreshRotation.animateTo(
                                    targetValue = 360f,
                                    animationSpec = tween(durationMillis = 420, easing = LinearEasing),
                                )
                            }
                            onRefresh()
                            if (scannerOpen && hasBtPermission) onStartNearbyScan()
                        },
                        shape = CircleShape,
                        color = if (tokens.isDark) tokens.surfaceHigh else tokens.surfaceContainer,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh Bluetooth devices",
                                tint = tokens.onSurface,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer { rotationZ = refreshRotation.value },
                            )
                        }
                    }
                }
            }

            if (!hasBtPermission) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surfaceLow,
                    border = BorderStroke(1.dp, tokens.nothingRed),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "NEARBY DEVICES PERMISSION NEEDED",
                                style = type.monoLabel,
                                color = tokens.nothingRed,
                            )
                            Text(
                                text = "Allow Bluetooth access to read paired earbuds.",
                                style = type.bodySmall,
                                color = tokens.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        ChipButton(label = "GRANT", selected = true, onClick = onRequestPermission)
                    }
                }
            }

            // 1. Top Active Bay (Hero Card)
            val heroModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                with(sharedTransitionScope) {
                    Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState(key = "hero-bay-card"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = HeroCardBoundsTransform,
                    )
                }
            } else {
                Modifier
            }

            NothingStaggeredEntrance(index = 0) {
                ActiveHardwareBayCard(
                    device = activeDevice,
                    cachedState = activeDevice?.address?.let { cachedDeviceStates[it.uppercase()] },
                    deviceCatalog = deviceCatalog,
                    phase = phase,
                    dismissedFailureAddress = dismissedFailureAddress,
                    keepStageSettled = keepHomeStageSettled,
                    tokens = tokens,
                    modifier = heroModifier,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    onDriverChipClick = {
                        activeDevice?.let { driverPickerTarget = it }
                    },
                    onManageClick = {
                        activeDevice?.let { manageTargetAddress = it.address }
                    },
                    onPrimaryAction = {
                        if (activeDevice == null) {
                            scannerOpen = true
                        } else if (phase is ConnectionPhase.Connecting && phase.address == activeDevice.address) {
                            onCancelConnect()
                        } else {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            dismissedFailureAddress = null
                            onConnectDevice(activeDevice.address)
                        }
                    },
                    onForceStopVendor = onOpenVendorAppSettings,
                    onDismissFailure = { addr ->
                        dismissedFailureAddress = addr
                        onCancelConnect()
                    },
                )
            }

            // 2. 2-Column Paired Audio Bento Grid
            if (audioDevices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "PAIRED AUDIO",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = "${audioDevices.size} SAVED",
                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                            color = tokens.onSurfaceVariant,
                        )
                    }

                    if (gridDevices.isNotEmpty()) {
                        val rows = remember(gridDevices) { gridDevices.chunked(2) }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            rows.forEachIndexed { rowIdx, pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    pair.forEachIndexed { colIdx, item ->
                                        val tileIndex = rowIdx * 2 + colIdx + 1
                                        val isTileConnecting =
                                            phase is ConnectionPhase.Connecting && phase.address == item.address
                                        val isTileFailed = phase is ConnectionPhase.Failed &&
                                            phase.address == item.address &&
                                            dismissedFailureAddress != item.address
                                        NothingStaggeredEntrance(
                                            index = tileIndex,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            BentoDeviceTile(
                                                item = item,
                                                cachedState = cachedDeviceStates[item.address.uppercase()],
                                                deviceCatalog = deviceCatalog,
                                                isConnecting = isTileConnecting,
                                                isFailed = isTileFailed,
                                                tokens = tokens,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    userManuallySelectedTile = true
                                                    selectedAddress = item.address
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    manageTargetAddress = item.address
                                                },
                                            )
                                        }
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsed Non-Audio Devices Footer Chip (expandable escape hatch if clicked)
            if (nonAudioDevices.isNotEmpty()) {
                val summary = remember(nonAudioDevices) {
                    nonAudioDevices
                        .take(2)
                        .joinToString(", ") { compactNonAudioTag(it.name) }
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = { showNonAudioDrawer = !showNonAudioDrawer },
                        shape = CircleShape,
                        color = tokens.surfaceLow,
                        border = BorderStroke(1.dp, tokens.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FilterAlt,
                                contentDescription = null,
                                tint = tokens.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "${nonAudioDevices.size} NON-AUDIO HIDDEN · $summary",
                                style = type.monoLabel,
                                color = tokens.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showNonAudioDrawer,
                        enter = expandVertically(tween(200, easing = BentoEase)) + fadeIn(),
                        exit = shrinkVertically(tween(150)) + fadeOut(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            nonAudioDevices.forEach { dev ->
                                Surface(
                                    onClick = { selectedAddress = dev.address },
                                    shape = RoundedCornerShape(14.dp),
                                    color = tokens.surfaceContainer,
                                    border = BorderStroke(1.dp, tokens.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = dev.name,
                                            fontFamily = SansFont,
                                            fontSize = 14.sp,
                                            color = tokens.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "INSPECT",
                                            style = type.monoLabel,
                                            color = tokens.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Scrim behind Nearby Scanner Sheet
        AnimatedVisibility(
            visible = scannerOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.54f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { scannerOpen = false },
            )
        }

        // Live Nearby Scanner Sheet (Anchored above the floating pill)
        AnimatedVisibility(
            visible = scannerOpen,
            enter = slideInVertically(tween(240, easing = BentoEase)) { it / 2 } +
                fadeIn(tween(200)) +
                scaleIn(initialScale = 0.96f, animationSpec = tween(220, easing = BentoEase)),
            exit = slideOutVertically(tween(180)) { it / 2 } +
                fadeOut(tween(150)) +
                scaleOut(targetScale = 0.96f, animationSpec = tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .padding(bottom = 78.dp),
        ) {
            NearbyScannerOverlayCard(
                nearbyDevices = nearbyDevices,
                isScanning = isScanningNearby,
                bluetoothEnabled = bluetoothEnabled,
                hasBtPermission = hasBtPermission,
                pairingState = pairingState,
                tokens = tokens,
                onClose = { scannerOpen = false },
                onRescan = onStartNearbyScan,
                onRequestPermission = onRequestPermission,
                onPairDevice = { onPairNearbyDevice(it.address) },
                onDismissPairingError = onDismissPairingState,
                onOpenBluetoothSettings = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            },
                        )
                    }
                },
            )
        }

        // Floating Bottom Radar Pill
        FloatingRadarPill(
            scannerOpen = scannerOpen,
            isScanning = isScanningNearby,
            tokens = tokens,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp),
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scannerOpen = !scannerOpen
            },
        )
    }

    driverPickerTarget?.let { target ->
        DriverPickerSheet(
            deviceName = target.name,
            activeFamily = target.family,
            tokens = tokens,
            onSelectDriver = { chosen ->
                onSetDriverOverride(target.address, chosen)
                driverPickerTarget = null
            },
            onDismiss = { driverPickerTarget = null },
        )
    }

    val manageTarget = remember(manageTargetAddress, pairedDevices) {
        manageTargetAddress?.let { addr ->
            pairedDevices.firstOrNull { it.address.equals(addr, ignoreCase = true) }
        }
    }
    if (manageTarget != null) {
        DeviceManageSheet(
            displayName = manageTarget.name,
            deviceAddress = manageTarget.address,
            pairedItem = manageTarget,
            liveState = cachedDeviceStates[manageTarget.address.uppercase()],
            tokens = rememberNothingSurfaceTokens(),
            onRenameDevice = onRenameDevice,
            onDisconnectAudio = onDisconnectAudio,
            onUnpairDevice = { addr ->
                val res = onUnpairDevice(addr)
                if (res.succeeded) {
                    manageTargetAddress = null
                    if (selectedAddress.equals(addr, ignoreCase = true)) {
                        selectedAddress = null
                    }
                }
                res
            },
            onOpenDriverPicker = { driverPickerTarget = manageTarget },
            onDismiss = { manageTargetAddress = null },
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ActiveHardwareBayCard(
    device: PairedEarbudItem?,
    cachedState: EarbudState?,
    deviceCatalog: DeviceCatalog,
    phase: ConnectionPhase,
    dismissedFailureAddress: String?,
    keepStageSettled: Boolean = false,
    tokens: ConnectSurfaceTokens,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onDriverChipClick: () -> Unit,
    onManageClick: () -> Unit = {},
    onPrimaryAction: () -> Unit,
    onForceStopVendor: (String) -> Unit,
    onDismissFailure: (String) -> Unit,
) {
    val type = LocalType.current
    val inspection = LocalInspectionMode.current

    val isConnecting = device != null &&
        phase is ConnectionPhase.Connecting &&
        phase.address == device.address
    val activeFailure = if (
        device != null &&
        phase is ConnectionPhase.Failed &&
        phase.address == device.address &&
        dismissedFailureAddress != device.address
    ) {
        phase
    } else {
        null
    }

    val isBtConnected = device?.isConnected == true
    val artwork = if (device != null) inferArtworkKind(device, deviceCatalog, cachedState) else HeroArtworkKind.EARBUDS
    val hardwareTag = if (device != null) inferHardwareBadge(device, artwork) else "AUDIO"

    val ledPulse = if (inspection || (!isBtConnected && !isConnecting)) {
        1f
    } else {
        val inf = rememberInfiniteTransition(label = "bayLedPulse")
        val v by inf.animateFloat(
            initialValue = 0.48f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(if (isConnecting) 650 else 2200, easing = FastOutSlowInEasing),
                RepeatMode.Reverse,
            ),
            label = "ledAlpha",
        )
        v
    }

    val statusDotColor by animateColorAsState(
        targetValue = when {
            activeFailure != null -> tokens.nothingRed
            isConnecting -> tokens.nothingRed
            isBtConnected -> tokens.statusActive
            else -> tokens.statusInactive
        },
        animationSpec = tween(150),
        label = "bayDotColor",
    )

    val cardBorderColor by animateColorAsState(
        targetValue = when {
            activeFailure != null || isConnecting -> tokens.nothingRed
            isBtConnected -> tokens.statusActive.copy(alpha = 0.88f)
            else -> tokens.outlineVariant
        },
        animationSpec = tween(180),
        label = "bayBorderColor",
    )
    val cardBorderWidth = if (isBtConnected || activeFailure != null || isConnecting) 1.5.dp else 1.dp

    val statusText = when {
        device == null -> "NO AUDIO HARDWARE"
        activeFailure != null -> activeFailure.title.uppercase()
        isConnecting -> "CONNECTING..."
        isBtConnected -> "CONNECTED"
        else -> "SAVED · STANDBY"
    }

    val rightBadgeText = when {
        device == null -> "SCAN"
        activeFailure != null -> "RETRY"
        isConnecting -> "SYNC"
        isBtConnected -> null
        else -> protocolShortTag(device.family)
    }

    val rightBadgeHighlight = activeFailure != null

    val primaryButtonLabel = when {
        device == null -> "SCAN NEARBY DEVICES"
        activeFailure != null -> "RETRY"
        isConnecting -> "CONNECTING · CANCEL"
        isBtConnected -> "OPEN CONTROLS"
        else -> "CONNECT"
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceLow,
        border = BorderStroke(cardBorderWidth, cardBorderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            DotMatrixBackdrop(tokens.dotMatrixTint)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Status Pill & Driver Override Chip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isBtConnected) {
                            tokens.statusActive.copy(alpha = 0.14f)
                        } else {
                            tokens.surfaceContainer
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isBtConnected) tokens.statusActive.copy(alpha = 0.55f) else tokens.outlineVariant,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .graphicsLayer {
                                        alpha = ledPulse
                                        val s = if (isBtConnected || isConnecting) 0.9f + 0.16f * ledPulse else 1f
                                        scaleX = s
                                        scaleY = s
                                    }
                                    .clip(CircleShape)
                                    .background(statusDotColor, CircleShape),
                            )
                            Text(
                                text = statusText,
                                style = type.monoLabel,
                                color = tokens.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (device != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                onClick = onDriverChipClick,
                                shape = CircleShape,
                                color = tokens.surfaceContainer,
                                border = BorderStroke(1.dp, tokens.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = driverBadgeLabel(device),
                                        style = type.monoLabel,
                                        color = tokens.onSurface,
                                        maxLines = 1,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = "Change driver",
                                        tint = tokens.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Surface(
                                onClick = onManageClick,
                                shape = CircleShape,
                                color = tokens.surfaceContainer,
                                border = BorderStroke(1.dp, tokens.outlineVariant),
                                modifier = Modifier.size(28.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreHoriz,
                                        contentDescription = "Manage device",
                                        tint = tokens.onSurface,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Live 3D Hardware Stage (3D Nothing case/buds for TWS; 3D neckband; vector stage for headphones)
                val nothingTokens = rememberNothingSurfaceTokens()
                val stageSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                    with(sharedTransitionScope) {
                        Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(key = "hero-3d-stage"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = HeroCardBoundsTransform,
                        )
                    }
                } else {
                    Modifier
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surfaceContainer.copy(alpha = if (tokens.isDark) 0.65f else 0.90f),
                    border = BorderStroke(1.dp, tokens.outlineVariant),
                    modifier = stageSharedModifier
                        .fillMaxWidth()
                        .height(156.dp),
                ) {
                    AnimatedContent(
                        targetState = (device?.address ?: "none") to artwork,
                        transitionSpec = {
                            (fadeIn(tween(220, easing = BentoEase)) +
                                scaleIn(initialScale = 0.94f, animationSpec = tween(220, easing = BentoEase))) togetherWith
                                (fadeOut(tween(150)) +
                                    scaleOut(targetScale = 0.96f, animationSpec = tween(150)))
                        },
                        label = "heroArtworkSwap",
                    ) { (addr, kind) ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (kind == HeroArtworkKind.EARBUDS) {
                                val (leftInCase, rightInCase) = if (isBtConnected && cachedState != null) {
                                    resolveDockState(cachedState)
                                } else {
                                    false to false
                                }
                                NothingCaseOpenStage(
                                    tokens = nothingTokens,
                                    height = 156.dp,
                                    replayKey = addr to isBtConnected,
                                    isConnected = isBtConnected,
                                    isChargingCase = isBtConnected && cachedState?.battery?.case?.charging == true,
                                    leftInCase = leftInCase,
                                    rightInCase = rightInCase,
                                    leftWorn = if (isBtConnected) cachedState?.leftWorn else null,
                                    rightWorn = if (isBtConnected) cachedState?.rightWorn else null,
                                    keepClosed = !isBtConnected,
                                    startSettled = keepStageSettled && isBtConnected,
                                    showTelemetryRings = true,
                                    previewProgress = if (isBtConnected) 1f else 0.42f,
                                )
                            } else if (kind == HeroArtworkKind.NECKBAND) {
                                NothingNeckbandStage(
                                    tokens = nothingTokens,
                                    height = 156.dp,
                                    replayKey = addr to isBtConnected,
                                    isConnected = isBtConnected,
                                    keepClosed = !isBtConnected,
                                    startSettled = keepStageSettled && isBtConnected,
                                    showTelemetryRings = true,
                                    previewProgress = if (isBtConnected) 1f else 0f,
                                )
                            } else {
                                ActiveBayVectorStage(
                                    kind = kind,
                                    isConnected = isBtConnected,
                                    isConnecting = isConnecting,
                                    tokens = tokens,
                                )
                            }
                        }
                    }
                }

                // Identity + Telemetry Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val titleSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
                            with(sharedTransitionScope) {
                                Modifier.sharedBounds(
                                    sharedContentState = rememberSharedContentState(key = "hero-device-title"),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = HeroCardBoundsTransform,
                                    resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(),
                                )
                            }
                        } else {
                            Modifier
                        }
                        AnimatedContent(
                            targetState = device?.name?.uppercase() ?: "NO PAIRED AUDIO",
                            transitionSpec = {
                                fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                            },
                            label = "bayTitleSwap",
                            modifier = titleSharedModifier,
                        ) { titleText ->
                            Text(
                                text = titleText,
                                fontFamily = DotoFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 22.sp,
                                lineHeight = 26.sp,
                                letterSpacing = 0.6.sp,
                                color = tokens.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val subline = when {
                            device == null -> "TAP + SCAN NEARBY BELOW TO PAIR"
                            isConnecting -> "$hardwareTag · OPENING CONTROL SOCKET"
                            isBtConnected -> buildList {
                                add(hardwareTag)
                                add(device.brandLabel.uppercase())
                                device.codecSummary?.let { add(it.uppercase()) } ?: add("READY")
                            }.joinToString(" · ")
                            else -> "$hardwareTag · ${device.brandLabel.uppercase()} · SAVED"
                        }
                        Text(
                            text = subline,
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (rightBadgeText != null) {
                        Spacer(Modifier.width(8.dp))

                        Surface(
                            shape = CircleShape,
                            color = if (rightBadgeHighlight) tokens.nothingRed else tokens.surfaceContainer,
                            border = if (rightBadgeHighlight) null else BorderStroke(1.dp, tokens.outlineVariant),
                        ) {
                            Text(
                                text = rightBadgeText,
                                style = type.monoLabel,
                                color = if (rightBadgeHighlight) tokens.onPrimaryContainer else tokens.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                if (activeFailure != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = activeFailure.reason,
                            fontFamily = SansFont,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = tokens.nothingRed,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            activeFailure.vendorPackage?.let { pkg ->
                                ChipButton(
                                    label = "FORCE STOP ${(activeFailure.vendorAppName ?: "VENDOR").uppercase()}",
                                    selected = false,
                                ) { onForceStopVendor(pkg) }
                            }
                            ChipButton(label = "DISMISS", selected = false) {
                                onDismissFailure(activeFailure.address)
                            }
                        }
                    }
                }

                // Full-Width Primary Action Pill
                val buttonBg by animateColorAsState(
                    targetValue = when {
                        isConnecting -> tokens.surfaceHigh
                        activeFailure != null -> tokens.primaryContainer
                        else -> tokens.onSurface
                    },
                    animationSpec = tween(150),
                    label = "primaryBtnBg",
                )
                val buttonText by animateColorAsState(
                    targetValue = when {
                        isConnecting -> tokens.onSurface
                        activeFailure != null -> tokens.onPrimaryContainer
                        else -> tokens.onInvertedSurface
                    },
                    animationSpec = tween(150),
                    label = "primaryBtnTxt",
                )

                Surface(
                    onClick = onPrimaryAction,
                    shape = CircleShape,
                    color = buttonBg,
                    border = if (isConnecting) BorderStroke(1.dp, tokens.nothingRed) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isConnecting) {
                            HandshakeBeatBars(
                                activeColor = tokens.nothingRed,
                                inactiveColor = tokens.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = primaryButtonLabel,
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            letterSpacing = 1.4.sp,
                            color = buttonText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveBayVectorStage(
    kind: HeroArtworkKind,
    isConnected: Boolean,
    isConnecting: Boolean,
    tokens: ConnectSurfaceTokens,
) {
    val inspection = LocalInspectionMode.current
    val inf = rememberInfiniteTransition(label = "bayVectorMotion")
    val floatOffset by inf.animateFloat(
        initialValue = -2.5f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "budLevitate",
    )
    val rippleProgress by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "connectRipple",
    )
    val ledBlink by inf.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (isConnecting) 600 else 2200, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "vectorLed",
    )

    val liveFloat = if (inspection || (!isConnected && !isConnecting)) 0f else floatOffset
    val liveLed = if (inspection) 1f else ledBlink
    val ledColor = when {
        isConnecting -> tokens.nothingRed
        isConnected -> tokens.statusActive
        else -> tokens.statusInactive
    }

    Canvas(modifier = Modifier.size(width = 160.dp, height = 112.dp)) {
        val w = size.width
        val h = size.height
        val u = h / 112f
        val offsetX = (w - 150f * u) / 2f

        // Expanding sonar signal wave behind hardware during Connecting handshake
        if (isConnecting && !inspection) {
            val cx = w / 2f
            val cy = h * 0.48f
            val maxR = h * 0.56f
            for (ringIdx in 0..1) {
                val p = (rippleProgress + ringIdx * 0.5f) % 1f
                drawCircle(
                    color = tokens.nothingRed.copy(alpha = (1f - p) * 0.42f),
                    radius = 16f * u + maxR * p,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }

        when (kind) {
            HeroArtworkKind.HEADPHONES -> {
                val band = Path().apply {
                    moveTo(offsetX + 42f * u, 62f * u)
                    cubicTo(
                        offsetX + 42f * u,
                        22f * u,
                        offsetX + 108f * u,
                        22f * u,
                        offsetX + 108f * u,
                        62f * u,
                    )
                }
                drawPath(
                    path = band,
                    color = tokens.onSurface,
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round),
                )
                drawRoundRect(
                    color = tokens.surfaceHigh,
                    topLeft = Offset(offsetX + 34f * u, 54f * u + liveFloat),
                    size = Size(18f * u, 36f * u),
                    cornerRadius = CornerRadius(9f * u, 9f * u),
                )
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(offsetX + 34f * u, 54f * u + liveFloat),
                    size = Size(18f * u, 36f * u),
                    cornerRadius = CornerRadius(9f * u, 9f * u),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawRoundRect(
                    color = tokens.surfaceHigh,
                    topLeft = Offset(offsetX + 98f * u, 54f * u - liveFloat),
                    size = Size(18f * u, 36f * u),
                    cornerRadius = CornerRadius(9f * u, 9f * u),
                )
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(offsetX + 98f * u, 54f * u - liveFloat),
                    size = Size(18f * u, 36f * u),
                    cornerRadius = CornerRadius(9f * u, 9f * u),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = ledColor.copy(alpha = liveLed),
                    radius = 2.8.dp.toPx(),
                    center = Offset(offsetX + 43f * u, 72f * u + liveFloat),
                )
                drawCircle(
                    color = tokens.nothingRed.copy(alpha = liveLed),
                    radius = 2.4.dp.toPx(),
                    center = Offset(offsetX + 107f * u, 72f * u - liveFloat),
                )
            }

            HeroArtworkKind.SPEAKER -> {
                drawRoundRect(
                    color = tokens.surfaceHigh,
                    topLeft = Offset(offsetX + 26f * u, 34f * u),
                    size = Size(98f * u, 48f * u),
                    cornerRadius = CornerRadius(12f * u, 12f * u),
                )
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(offsetX + 26f * u, 34f * u),
                    size = Size(98f * u, 48f * u),
                    cornerRadius = CornerRadius(12f * u, 12f * u),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = tokens.outline,
                    radius = 13f * u,
                    center = Offset(offsetX + 52f * u, 58f * u),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
                drawCircle(
                    color = tokens.outline,
                    radius = 13f * u,
                    center = Offset(offsetX + 98f * u, 58f * u),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
                drawCircle(
                    color = ledColor.copy(alpha = liveLed),
                    radius = 3.dp.toPx(),
                    center = Offset(offsetX + 75f * u, 58f * u),
                )
            }

            HeroArtworkKind.WATCH -> {
                drawRoundRect(
                    color = tokens.surfaceHigh,
                    topLeft = Offset(offsetX + 54f * u, 28f * u),
                    size = Size(42f * u, 56f * u),
                    cornerRadius = CornerRadius(14f * u, 14f * u),
                )
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(offsetX + 54f * u, 28f * u),
                    size = Size(42f * u, 56f * u),
                    cornerRadius = CornerRadius(14f * u, 14f * u),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = ledColor.copy(alpha = liveLed),
                    radius = 3.dp.toPx(),
                    center = Offset(offsetX + 75f * u, 56f * u),
                )
            }

            else -> {
                // Charging case + angled floating TWS earbuds matching the HTML hero SVG
                val lid = Path().apply {
                    moveTo(offsetX + 40f * u, 56f * u)
                    cubicTo(
                        offsetX + 40f * u,
                        42f * u,
                        offsetX + 110f * u,
                        42f * u,
                        offsetX + 110f * u,
                        56f * u,
                    )
                }
                drawPath(
                    path = lid,
                    color = tokens.outline,
                    style = Stroke(width = 1.2.dp.toPx()),
                )
                drawRoundRect(
                    color = tokens.surfaceContainer,
                    topLeft = Offset(offsetX + 34f * u, 56f * u),
                    size = Size(82f * u, 40f * u),
                    cornerRadius = CornerRadius(18f * u, 18f * u),
                )
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(offsetX + 34f * u, 56f * u),
                    size = Size(82f * u, 40f * u),
                    cornerRadius = CornerRadius(18f * u, 18f * u),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = ledColor.copy(alpha = liveLed),
                    radius = 3f * u,
                    center = Offset(offsetX + 75f * u, 76f * u),
                )

                // Left Bud (-10 deg)
                rotate(degrees = -10f, pivot = Offset(offsetX + 48f * u, 34f * u + liveFloat)) {
                    drawRoundRect(
                        color = tokens.surfaceHigh,
                        topLeft = Offset(offsetX + 44f * u, 30f * u + liveFloat),
                        size = Size(7f * u, 20f * u),
                        cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
                    )
                    drawRoundRect(
                        color = tokens.onSurface,
                        topLeft = Offset(offsetX + 44f * u, 30f * u + liveFloat),
                        size = Size(7f * u, 20f * u),
                        cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
                        style = Stroke(width = 1.3.dp.toPx()),
                    )
                    drawCircle(
                        color = tokens.surfaceHigh,
                        radius = 9f * u,
                        center = Offset(offsetX + 47f * u, 26f * u + liveFloat),
                    )
                    drawCircle(
                        color = tokens.onSurface,
                        radius = 9f * u,
                        center = Offset(offsetX + 47f * u, 26f * u + liveFloat),
                        style = Stroke(width = 1.3.dp.toPx()),
                    )
                    drawCircle(
                        color = tokens.nothingRed.copy(alpha = liveLed),
                        radius = 2f * u,
                        center = Offset(offsetX + 47f * u, 26f * u + liveFloat),
                    )
                }

                // Right Bud (+10 deg)
                rotate(degrees = 10f, pivot = Offset(offsetX + 102f * u, 34f * u - liveFloat)) {
                    drawRoundRect(
                        color = tokens.surfaceHigh,
                        topLeft = Offset(offsetX + 99f * u, 30f * u - liveFloat),
                        size = Size(7f * u, 20f * u),
                        cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
                    )
                    drawRoundRect(
                        color = tokens.onSurface,
                        topLeft = Offset(offsetX + 99f * u, 30f * u - liveFloat),
                        size = Size(7f * u, 20f * u),
                        cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
                        style = Stroke(width = 1.3.dp.toPx()),
                    )
                    drawCircle(
                        color = tokens.surfaceHigh,
                        radius = 9f * u,
                        center = Offset(offsetX + 102f * u, 26f * u - liveFloat),
                    )
                    drawCircle(
                        color = tokens.onSurface,
                        radius = 9f * u,
                        center = Offset(offsetX + 102f * u, 26f * u - liveFloat),
                        style = Stroke(width = 1.3.dp.toPx()),
                    )
                    drawCircle(
                        color = tokens.nothingRed.copy(alpha = liveLed),
                        radius = 2f * u,
                        center = Offset(offsetX + 102f * u, 26f * u - liveFloat),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BentoDeviceTile(
    item: PairedEarbudItem,
    cachedState: EarbudState?,
    deviceCatalog: DeviceCatalog,
    isConnecting: Boolean,
    isFailed: Boolean,
    tokens: ConnectSurfaceTokens,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val type = LocalType.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 450f),
        label = "bentoTilePress",
    )

    val artwork = inferArtworkKind(item, deviceCatalog, cachedState)
    val dotColor = when {
        isFailed || isConnecting -> tokens.nothingRed
        item.isConnected -> tokens.statusActive
        else -> tokens.outline
    }
    val borderColor = when {
        isFailed || isConnecting -> tokens.nothingRed
        item.isConnected -> tokens.statusActive.copy(alpha = 0.55f)
        else -> tokens.outlineVariant
    }
    val statusCaption = when {
        isFailed -> "RETRY"
        isConnecting -> "CONNECTING..."
        item.isConnected -> "BT READY"
        else -> "CONNECT"
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = tokens.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BentoMiniIcon(kind = artwork, tokens = tokens)
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor, CircleShape),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.name,
                    fontFamily = SansFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    color = tokens.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusCaption,
                    style = type.monoLabel,
                    color = if (item.isConnected) tokens.statusActive else tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BentoMiniIcon(
    kind: HeroArtworkKind,
    tokens: ConnectSurfaceTokens,
) {
    Canvas(modifier = Modifier.size(28.dp)) {
        val u = size.minDimension / 32f
        val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            HeroArtworkKind.NECKBAND -> {
                val collar = Path().apply {
                    moveTo(8f * u, 18f * u)
                    cubicTo(6f * u, 10f * u, 10f * u, 6f * u, 16f * u, 6f * u)
                    cubicTo(22f * u, 6f * u, 26f * u, 10f * u, 24f * u, 18f * u)
                }
                drawPath(collar, color = tokens.onSurface, style = stroke)
                drawCircle(color = tokens.onSurface, radius = 2.2f * u, center = Offset(14f * u, 23.5f * u), style = Stroke(width = 1.2.dp.toPx()))
                drawCircle(color = tokens.nothingRed, radius = 2.2f * u, center = Offset(18.5f * u, 23.5f * u), style = Stroke(width = 1.2.dp.toPx()))
            }

            HeroArtworkKind.HEADPHONES -> {
                val band = Path().apply {
                    moveTo(8f * u, 17f * u)
                    cubicTo(8f * u, 10f * u, 24f * u, 10f * u, 24f * u, 17f * u)
                }
                drawPath(band, color = tokens.onSurface, style = stroke)
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(6f * u, 16f * u),
                    size = Size(5f * u, 9f * u),
                    cornerRadius = CornerRadius(2.5f * u, 2.5f * u),
                    style = stroke,
                )
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(21f * u, 16f * u),
                    size = Size(5f * u, 9f * u),
                    cornerRadius = CornerRadius(2.5f * u, 2.5f * u),
                    style = stroke,
                )
            }

            HeroArtworkKind.SPEAKER -> {
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(6f * u, 10f * u),
                    size = Size(20f * u, 12f * u),
                    cornerRadius = CornerRadius(3f * u, 3f * u),
                    style = stroke,
                )
                drawCircle(
                    color = tokens.onSurfaceVariant,
                    radius = 2.2f * u,
                    center = Offset(12f * u, 16f * u),
                    style = Stroke(width = 1.1.dp.toPx()),
                )
                drawCircle(
                    color = tokens.onSurfaceVariant,
                    radius = 2.2f * u,
                    center = Offset(20f * u, 16f * u),
                    style = Stroke(width = 1.1.dp.toPx()),
                )
            }

            HeroArtworkKind.WATCH -> {
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(9f * u, 7f * u),
                    size = Size(14f * u, 18f * u),
                    cornerRadius = CornerRadius(4f * u, 4f * u),
                    style = stroke,
                )
            }

            else -> {
                // TWS charging case or buds silhouette
                drawRoundRect(
                    color = tokens.onSurface,
                    topLeft = Offset(6f * u, 10f * u),
                    size = Size(20f * u, 14f * u),
                    cornerRadius = CornerRadius(5f * u, 5f * u),
                    style = stroke,
                )
                drawCircle(
                    color = tokens.onSurfaceVariant,
                    radius = 1.5f * u,
                    center = Offset(16f * u, 17f * u),
                )
            }
        }
    }
}

@Composable
private fun NearbyScannerOverlayCard(
    nearbyDevices: List<NearbyDiscoveredDevice>,
    isScanning: Boolean,
    bluetoothEnabled: Boolean,
    hasBtPermission: Boolean,
    pairingState: PairingState,
    tokens: ConnectSurfaceTokens,
    onClose: () -> Unit,
    onRescan: () -> Unit,
    onRequestPermission: () -> Unit,
    onPairDevice: (NearbyDiscoveredDevice) -> Unit,
    onDismissPairingError: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
) {
    val type = LocalType.current
    val inspection = LocalInspectionMode.current
    val pulse = if (inspection || !isScanning) {
        1f
    } else {
        val inf = rememberInfiniteTransition(label = "scannerDot")
        val v by inf.animateFloat(
            initialValue = 0.4f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "scanAlpha",
        )
        v
    }

    val activePairing = pairingState as? PairingState.Pairing
    val failedPairing = pairingState as? PairingState.Failed

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tokens.surfaceHigh,
        border = BorderStroke(1.dp, tokens.outline),
        shadowElevation = 18.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .graphicsLayer { alpha = pulse }
                            .clip(CircleShape)
                            .background(tokens.nothingRed, CircleShape),
                    )
                    Text(
                        text = if (isScanning) "NEARBY BLE AUDIO" else "NEARBY SCANNER",
                        style = type.monoLabel,
                        color = tokens.onSurface,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasBtPermission && bluetoothEnabled && !isScanning && activePairing == null) {
                        Text(
                            text = "RESCAN",
                            style = type.monoLabel,
                            color = tokens.nothingRed,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRescan)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = "CLOSE",
                        style = type.monoLabel,
                        color = tokens.onSurfaceVariant,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClose)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            when {
                !hasBtPermission -> {
                    Text(
                        text = "Grant Bluetooth permission to scan for nearby earbuds.",
                        style = type.bodySmall,
                        color = tokens.onSurfaceVariant,
                    )
                    ChipButton(label = "GRANT PERMISSION", selected = true, onClick = onRequestPermission)
                }

                !bluetoothEnabled -> {
                    Text(
                        text = "Turn on Bluetooth to discover nearby earbuds.",
                        style = type.bodySmall,
                        color = tokens.onSurfaceVariant,
                    )
                    ChipButton(label = "OPEN BLUETOOTH", selected = false, onClick = onOpenBluetoothSettings)
                }

                activePairing != null -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = tokens.nothingRed,
                            )
                            Column {
                                Text(
                                    text = activePairing.name,
                                    fontFamily = SansFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp,
                                    color = tokens.onSurface,
                                )
                                Text(
                                    text = activePairing.statusText,
                                    style = type.monoLabel,
                                    color = tokens.onSurfaceVariant,
                                )
                            }
                        }
                        ChipButton(label = "CANCEL", selected = false, onClick = onDismissPairingError)
                    }
                }

                failedPairing != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${failedPairing.name}: ${failedPairing.reason}",
                            style = type.bodySmall,
                            color = tokens.nothingRed,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChipButton(label = "SCAN AGAIN", selected = true) {
                                onDismissPairingError()
                                onRescan()
                            }
                            ChipButton(label = "SYSTEM BT", selected = false, onClick = onOpenBluetoothSettings)
                        }
                    }
                }

                nearbyDevices.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (isScanning) {
                                "Listening for nearby earbuds in pairing mode..."
                            } else {
                                "No unbonded earbuds discovered yet. Hold your case button for 3s and rescan."
                            },
                            style = type.bodySmall,
                            color = tokens.onSurfaceVariant,
                        )
                        Text(
                            text = "SYSTEM BLUETOOTH",
                            style = type.monoLabel,
                            color = tokens.onSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onOpenBluetoothSettings)
                                .padding(vertical = 2.dp),
                        )
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        nearbyDevices.forEachIndexed { idx, dev ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = tokens.surfaceContainer,
                                border = BorderStroke(1.dp, tokens.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = dev.name,
                                            fontFamily = SansFont,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 15.sp,
                                            color = tokens.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${protocolShortTag(dev.family)} · ${dev.rssi} DBM",
                                            style = type.monoLabel.copy(fontFeatureSettings = "tnum"),
                                            color = tokens.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Spacer(Modifier.width(8.dp))

                                    val primaryRow = idx == 0
                                    Surface(
                                        onClick = { onPairDevice(dev) },
                                        shape = CircleShape,
                                        color = if (primaryRow) tokens.onSurface else tokens.surfaceLow,
                                        border = if (primaryRow) null else BorderStroke(1.dp, tokens.outlineVariant),
                                    ) {
                                        Text(
                                            text = "PAIR",
                                            style = type.monoLabel,
                                            color = if (primaryRow) tokens.onInvertedSurface else tokens.onSurface,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingRadarPill(
    scannerOpen: Boolean,
    isScanning: Boolean,
    tokens: ConnectSurfaceTokens,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val inspection = LocalInspectionMode.current
    val radarSpin = if (inspection || !isScanning) {
        0f
    } else {
        val inf = rememberInfiniteTransition(label = "radarPillSpin")
        val a by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
            label = "radarDeg",
        )
        a
    }

    val borderColor by animateColorAsState(
        targetValue = if (scannerOpen) tokens.nothingRed else tokens.outline,
        animationSpec = tween(150),
        label = "radarPillBorder",
    )

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = tokens.surfaceHigh,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 10.dp,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (scannerOpen) Icons.Rounded.Close else Icons.Rounded.Radar,
                contentDescription = null,
                tint = tokens.nothingRed,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = if (scannerOpen) 0f else radarSpin },
            )
            Text(
                text = if (scannerOpen) "CLOSE SCAN" else "+ SCAN NEARBY",
                fontFamily = MonoFont,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                letterSpacing = 1.4.sp,
                color = tokens.onSurface,
            )
        }
    }
}

private fun inferArtworkKind(
    item: PairedEarbudItem,
    catalog: DeviceCatalog = DeviceCatalog(),
    cachedState: EarbudState? = null,
): HeroArtworkKind {
    if (!item.isAudioDevice) return HeroArtworkKind.WATCH
    val catalogForm = cachedState?.formFactor
        ?: catalog.findModel(item.name)?.ui?.formFactor
    when (catalogForm) {
        UiFormFactor.NECKBAND -> return HeroArtworkKind.NECKBAND
        UiFormFactor.OVER_EAR -> return HeroArtworkKind.HEADPHONES
        UiFormFactor.TWS_STEM_CASE, UiFormFactor.TWS_COMPACT, UiFormFactor.OPEN_EAR -> return HeroArtworkKind.EARBUDS
        null -> Unit
    }
    val lower = item.name.lowercase()
    return when {
        listOf("bar", "speaker", "soundbar", "boom", "flip", "charge", "pulse", "juke")
            .any { it in lower } -> HeroArtworkKind.SPEAKER
        listOf("neckband", "bullets", "rockerz 2", "rockerz 3", "rockerz 1", "oneplus z", "wireless z", "collar", "encobands", "m32", "m33")
            .any { it in lower } -> HeroArtworkKind.NECKBAND
        listOf("wh-", "quietcomfort", "qc", "headphone", "studio", "tune 7", "space q", "accentum", "momentum")
            .any { it in lower } -> HeroArtworkKind.HEADPHONES
        else -> HeroArtworkKind.EARBUDS
    }
}

private fun inferHardwareBadge(item: PairedEarbudItem, artwork: HeroArtworkKind): String {
    if (!item.isAudioDevice) return "OTHER"
    return when (artwork) {
        HeroArtworkKind.SPEAKER -> "SPEAKER"
        HeroArtworkKind.NECKBAND -> "NECKBAND"
        HeroArtworkKind.HEADPHONES -> "HEADPHONES"
        HeroArtworkKind.EARBUDS -> "TWS"
        HeroArtworkKind.WATCH -> "OTHER"
        HeroArtworkKind.PAIR -> "PAIR"
        HeroArtworkKind.DEMO -> "DEMO"
        HeroArtworkKind.CATALOG -> "JSON"
    }
}

private fun driverBadgeLabel(item: PairedEarbudItem): String = protocolShortTag(item.family)

private fun protocolShortTag(family: DriverFamily): String = when (family) {
    DriverFamily.NOTHING_CMF -> "NOTHING"
    DriverFamily.ONEPLUS_OPO -> "OPOV1"
    DriverFamily.JABRA_GNP -> "JABRA GNP"
    DriverFamily.JABRA_GAIA -> "GAIA V3"
    DriverFamily.BOAT_BES -> "BES TOTA"
    DriverFamily.SOUNDCORE -> "SOUNDCORE"
    DriverFamily.SONY_TANDEM -> "SONY"
    DriverFamily.BOSE_BMAP -> "BOSE"
    DriverFamily.SAMSUNG_BUDS -> "GALAXY"
    DriverFamily.SENNHEISER_GAIA -> "SENNHEISER"
    DriverFamily.JBL_HAA -> "JBL"
    DriverFamily.APPLE_AAP -> "APPLE"
    DriverFamily.BLUETRUM_ABMATE -> "AB-MATE"
    DriverFamily.CHIPSET_PROBE, DriverFamily.UNIVERSAL_ONLY -> "UNIVERSAL"
}

private fun compactNonAudioTag(name: String): String {
    val first = name.trim().split(Regex("[\\s_-]+")).firstOrNull()?.uppercase().orEmpty()
    return if (first.length <= 7) first else first.take(7)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ConnectScreenPreview() {
    OpenBudsTheme(darkTheme = true) {
        ConnectScreen(
            pairedDevices = listOf(
                PairedEarbudItem("50:C2:75:2B:93:3B", "SANDY", DriverFamily.JABRA_GNP, "Jabra / Sound+", isConnected = true),
                PairedEarbudItem("11:22:33:44:55:66", "CMF Buds", DriverFamily.NOTHING_CMF, "Nothing / CMF", isConnected = false),
                PairedEarbudItem("22:33:44:55:66:77", "Bullets Z2", DriverFamily.ONEPLUS_OPO, "OnePlus / HeyMelody", isConnected = false),
                PairedEarbudItem("33:44:55:66:77:88", "WH-1000XM4", DriverFamily.SONY_TANDEM, "Sony", isConnected = false),
                PairedEarbudItem("AA:BB:CC:DD:EE:FF", "JukeBar 200A", DriverFamily.BOAT_BES, "boAt", isConnected = false),
                PairedEarbudItem("99:88:77:66:55:44", "Watch 2 Pro", DriverFamily.UNIVERSAL_ONLY, "Watch", isConnected = false, isAudioDevice = false),
                PairedEarbudItem("88:77:66:55:44:33", "MX Master", DriverFamily.UNIVERSAL_ONLY, "Mouse", isConnected = false, isAudioDevice = false),
            ),
            phase = ConnectionPhase.Idle,
            hasBtPermission = true,
            onRequestPermission = {},
            onRefresh = {},
            onConnectDevice = {},
            onCancelConnect = {},
            onOpenVendorAppSettings = {},
            onSetDriverOverride = { _, _ -> },
            onStartDemo = {},
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ConnectScreenPairScanPreview() {
    OpenBudsTheme(darkTheme = true) {
        ConnectScreen(
            pairedDevices = listOf(
                PairedEarbudItem("50:C2:75:2B:93:3B", "SANDY", DriverFamily.JABRA_GNP, "Jabra / Sound+", isConnected = true),
                PairedEarbudItem("11:22:33:44:55:66", "CMF Buds", DriverFamily.NOTHING_CMF, "Nothing / CMF", isConnected = false),
                PairedEarbudItem("22:33:44:55:66:77", "Bullets Z2", DriverFamily.ONEPLUS_OPO, "OnePlus / HeyMelody", isConnected = false),
            ),
            phase = ConnectionPhase.Idle,
            hasBtPermission = true,
            nearbyDevices = listOf(
                NearbyDiscoveredDevice("CA:FE:BA:BE:00:01", "Nothing Ear (a)", "NOTHING / CMF", DriverFamily.NOTHING_CMF, -42),
                NearbyDiscoveredDevice("CA:FE:BA:BE:00:02", "Buds Wireless 3", "BOAT / BES TOTA", DriverFamily.BOAT_BES, -58),
            ),
            isScanningNearby = true,
            bluetoothEnabled = true,
            initialScannerOpen = true,
            onRequestPermission = {},
            onRefresh = {},
            onConnectDevice = {},
            onCancelConnect = {},
            onOpenVendorAppSettings = {},
            onSetDriverOverride = { _, _ -> },
            onStartDemo = {},
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ConnectScreenLightPreview() {
    OpenBudsTheme(darkTheme = false) {
        ConnectScreen(
            pairedDevices = listOf(
                PairedEarbudItem("50:C2:75:2B:93:3B", "SANDY", DriverFamily.JABRA_GNP, "Jabra / Sound+", isConnected = true),
                PairedEarbudItem("11:22:33:44:55:66", "CMF Buds Pro 2", DriverFamily.NOTHING_CMF, "Nothing / CMF", isConnected = false),
                PairedEarbudItem("22:33:44:55:66:77", "realme TechLife Buds T100", DriverFamily.ONEPLUS_OPO, "OnePlus / HeyMelody", isConnected = false),
            ),
            phase = ConnectionPhase.Connecting("50:C2:75:2B:93:3B", "SANDY"),
            hasBtPermission = true,
            onRequestPermission = {},
            onRefresh = {},
            onConnectDevice = {},
            onCancelConnect = {},
            onOpenVendorAppSettings = {},
            onSetDriverOverride = { _, _ -> },
            onStartDemo = {},
        )
    }
}
