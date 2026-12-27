package com.openbadge.ui.devices

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openbadge.R
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.data.LanguagePreference
import com.openbadge.data.LocalPreferences
import com.openbadge.data.ThemePreference
import com.openbadge.transfer.TransferState
import com.openbadge.ui.media.MediaScreen
import com.openbadge.ui.settings.SettingsScreen

private enum class MainTab { Device, Media, Settings }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    preferences: LocalPreferences,
    onThemeChange: (ThemePreference) -> Unit,
    onLanguageChange: (LanguagePreference) -> Unit,
    onSaveAndSelectBadge: (DiscoveredDevice) -> Unit,
    onRenameBadge: (String, String) -> Unit,
    onForgetBadge: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: DevicesViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val imageState by viewModel.image.collectAsStateWithLifecycle()
    val videoState by viewModel.video.collectAsStateWithLifecycle()
    val transferState by viewModel.transfer.collectAsStateWithLifecycle()
    val mediaAssets by viewModel.mediaAssets.collectAsStateWithLifecycle(initialValue = emptyList())
    val transferHistory by viewModel.transferHistory.collectAsStateWithLifecycle(initialValue = emptyList())
    val preparedCacheBytes by viewModel.preparedCacheBytes.collectAsStateWithLifecycle(initialValue = 0L)
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.Device) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { viewModel.onPermissionResult() }
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(viewModel::onImagePicked) }
    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(viewModel::onVideoPicked) }

    LaunchedEffect(state.hasPermission) {
        if (state.hasPermission && state.devices.isEmpty() && state.profile == null) viewModel.startScan()
    }

    val selectedBadge = preferences.badges.firstOrNull {
        it.address == preferences.selectedBadgeAddress
    }
    val activeProfile = state.profile?.takeIf {
        it.device.address == preferences.selectedBadgeAddress
    }

    fun selectBadge(device: DiscoveredDevice) {
        onSaveAndSelectBadge(device)
        viewModel.connect(device)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(selectedTab.titleResource())) })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == MainTab.Device,
                    onClick = { selectedTab = MainTab.Device },
                    icon = { Icon(Icons.Outlined.DevicesOther, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_device)) },
                )
                NavigationBarItem(
                    selected = selectedTab == MainTab.Media,
                    onClick = { selectedTab = MainTab.Media },
                    icon = { Icon(Icons.Outlined.Image, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_media)) },
                )
                NavigationBarItem(
                    selected = selectedTab == MainTab.Settings,
                    onClick = { selectedTab = MainTab.Settings },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_settings)) },
                )
            }
        },
    ) { innerPadding ->
        when (selectedTab) {
            MainTab.Device -> DeviceScreen(
                state = state,
                preferences = preferences,
                transferState = transferState,
                onScan = {
                    if (state.scanning) viewModel.stopScan() else viewModel.startScan()
                },
                onSelectBadge = ::selectBadge,
                onRenameBadge = onRenameBadge,
                onForgetBadge = { address ->
                    if (state.profile?.device?.address == address) viewModel.disconnect()
                    onForgetBadge(address)
                },
                onRequestPermission = { permissionLauncher.launch(AppPermissions.required()) },
                onDisconnect = viewModel::disconnect,
                modifier = Modifier.padding(innerPadding),
            )

            MainTab.Media -> MediaScreen(
                selectedBadge = selectedBadge,
                dialInfo = activeProfile?.dialInfo,
                freeSpaceBytes = activeProfile?.remainSpaceBytes,
                isConnecting = state.connectingAddress == preferences.selectedBadgeAddress,
                imageState = imageState,
                videoSelection = videoState,
                transferState = transferState,
                mediaAssets = mediaAssets,
                transferHistory = transferHistory,
                preparedCacheBytes = preparedCacheBytes,
                onPickImage = {
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onPickVideo = {
                    videoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                    )
                },
                onVideoSegmentChanged = viewModel::onVideoSegmentChanged,
                onPrepareVideo = viewModel::onPrepareVideo,
                onConnectSelected = {
                    if (!state.hasPermission) {
                        permissionLauncher.launch(AppPermissions.required())
                    } else {
                        selectedBadge?.let { badge ->
                            selectBadge(
                                DiscoveredDevice(
                                    address = badge.address,
                                    name = badge.advertisedName ?: badge.alias,
                                    rssi = 0,
                                ),
                            )
                        }
                    }
                },
                onOpenDevices = { selectedTab = MainTab.Device },
                onSend = viewModel::onSendMedia,
                onCancelTransfer = viewModel::onCancelTransfer,
                onDismissTransfer = viewModel::dismissTransferStatus,
                onSelectAsset = viewModel::onSelectAsset,
                onToggleFavorite = viewModel::toggleFavorite,
                onDeleteAsset = viewModel::deleteAsset,
                onClearHistory = viewModel::clearTransferHistory,
                onClearPreparedCache = viewModel::clearPreparedCache,
                onCreateText = viewModel::createTextContent,
                onCreateQr = viewModel::createQrContent,
                onCreatePattern = viewModel::createPattern,
                onApplyCrop = viewModel::applyCrop,
                modifier = Modifier.padding(innerPadding),
            )

            MainTab.Settings -> SettingsScreen(
                preferences = preferences,
                onThemeChange = onThemeChange,
                onLanguageChange = onLanguageChange,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}

private fun MainTab.titleResource(): Int = when (this) {
    MainTab.Device -> R.string.nav_device
    MainTab.Media -> R.string.nav_media
    MainTab.Settings -> R.string.nav_settings
}
