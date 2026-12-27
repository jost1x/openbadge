package com.openbadge.ui.devices

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openbadge.R
import com.openbadge.core.protocol.DialInfo
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.core.protocol.ImageAlgorithm
import com.openbadge.transfer.TransferState

/**
 * Device discovery and profile readout: the first feature that can be
 * validated against physical BG02 hardware. Transfers arrive in later
 * milestones and are intentionally absent here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(modifier: Modifier = Modifier) {
    val viewModel: DevicesViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val imageState by viewModel.image.collectAsStateWithLifecycle()
    val transferState by viewModel.transfer.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { viewModel.onPermissionResult() }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(viewModel::onImagePicked) }

    LaunchedEffect(Unit) {
        if (state.hasPermission) viewModel.startScan()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        buildString {
                            append(stringResource(R.string.devices_title))
                            append("  ·  v")
                            append(com.openbadge.BuildConfig.VERSION_NAME)
                        },
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.hasPermission) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.permission_needed_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.permission_needed_body),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = { permissionLauncher.launch(AppPermissions.required()) }) {
                            Text(stringResource(R.string.permission_action))
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            if (state.scanning) R.string.scanning else R.string.scan_paused,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            if (state.scanning) viewModel.stopScan() else viewModel.startScan()
                        },
                    ) {
                        Text(stringResource(if (state.scanning) R.string.stop else R.string.rescan))
                    }
                }

                state.error?.let { message ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.error_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(message, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = viewModel::clearError) {
                                Text(stringResource(R.string.dismiss))
                            }
                        }
                    }
                }

                state.connectingAddress?.let { address ->
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.connecting, address),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }

                state.profile?.let { profile ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) {
                            Row {
                                Text(
                                    stringResource(R.string.profile_title, profile.device.name ?: profile.device.address),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::disconnect) {
                                    Text(stringResource(R.string.disconnect))
                                }
                            }
                            val dial = profile.dialInfo
                            if (dial != null) {
                                Text(
                                    stringResource(
                                        R.string.profile_dimensions,
                                        dial.width,
                                        dial.height,
                                    ),
                                )
                                Text(
                                    stringResource(
                                        R.string.profile_algorithm,
                                        algorithmLabel(dial.imageAlgorithm),
                                    ),
                                )
                                if (dial.shortPkgLength > 0) {
                                    Text(
                                        stringResource(R.string.profile_chunk, dial.shortPkgLength),
                                    )
                                }
                            } else {
                                Text(
                                    stringResource(R.string.profile_no_dial_info),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            profile.remainSpaceBytes?.let { free ->
                                Text(stringResource(R.string.profile_free, free))
                            }
                        }
                    }
                }

                state.profile?.dialInfo?.let { dial ->
                    TransferSection(
                        imageState = imageState,
                        transferState = transferState,
                        dial = dial,
                        onPickImage = { pickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        ) },
                        onSend = viewModel::onSendImage,
                        onSendTestAnimation = viewModel::onSendTestAnimation,
                        onCancelTransfer = viewModel::onCancelTransfer,
                        onDismissTransfer = viewModel::dismissTransferStatus,
                        onClearImage = viewModel::clearImage,
                    )
                }

                if (state.devices.isEmpty() && state.scanning && state.profile == null) {
                    Text(
                        stringResource(R.string.no_devices),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                state.devices.forEach { device ->
                    DeviceRow(
                        device = device,
                        enabled = state.connectingAddress == null &&
                            state.profile == null &&
                            transferState !is TransferState.Sending &&
                            transferState !is TransferState.Running,
                        onClick = { viewModel.connect(device) },
                    )
                }

                // Build footer: makes it obvious which build is installed.
                Text(
                    text = "OpenBadge v${com.openbadge.BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(
    device: DiscoveredDevice,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    device.name ?: stringResource(R.string.unknown_device),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    device.address,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("${device.rssi} dBm", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun algorithmLabel(algorithm: ImageAlgorithm): String = stringResource(
    when (algorithm) {
        ImageAlgorithm.JPEG_444 -> R.string.algorithm_jpeg
        ImageAlgorithm.JIELI_BR35 -> R.string.algorithm_br35
        ImageAlgorithm.JIELI_BR28 -> R.string.algorithm_br28
    },
)

/**
 * Image preparation + upload controls, shown only for a connected device
 * with a readable JPEG-algorithm profile.
 */
@Composable
private fun TransferSection(
    imageState: DevicesViewModel.ImageState,
    transferState: TransferState,
    dial: DialInfo,
    onPickImage: () -> Unit,
    onSend: () -> Unit,
    onSendTestAnimation: () -> Unit,
    onCancelTransfer: () -> Unit,
    onDismissTransfer: () -> Unit,
    onClearImage: () -> Unit,
) {
    val busy = transferState is TransferState.Sending ||
        transferState is TransferState.Running ||
        transferState is TransferState.Verifying

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.transfer_section_title),
                style = MaterialTheme.typography.titleMedium,
            )

            when (imageState) {
                DevicesViewModel.ImageState.None ->
                    OutlinedButton(onClick = onPickImage, enabled = !busy) {
                        Text(stringResource(R.string.pick_image))
                    }

                DevicesViewModel.ImageState.Preparing -> {
                    Text(
                        stringResource(R.string.preparing_image),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                is DevicesViewModel.ImageState.Error -> {
                    Text(
                        imageState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onPickImage) {
                        Text(stringResource(R.string.pick_another))
                    }
                }

                is DevicesViewModel.ImageState.Ready -> {
                    Image(
                        bitmap = imageState.preview.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(120.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Text(
                        stringResource(
                            if (imageState.isAnimation) R.string.animation_ready
                            else R.string.image_ready,
                            imageState.sizeKb,
                            imageState.frameCount,
                            dial.width,
                            dial.height,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onSend, enabled = !busy) {
                            Text(stringResource(R.string.send))
                        }
                        OutlinedButton(onClick = onPickImage, enabled = !busy) {
                            Text(stringResource(R.string.pick_another))
                        }
                    }
                }
            }

            OutlinedButton(onClick = onSendTestAnimation, enabled = !busy) {
                Text(stringResource(R.string.send_test_animation))
            }

            when (transferState) {
                is TransferState.Running -> {
                    Text(
                        stringResource(
                            when (transferState.label) {
                                com.openbadge.transfer.SetupPhase.Connecting ->
                                    R.string.transfer_phase_connecting
                                com.openbadge.transfer.SetupPhase.ReadingProfile ->
                                    R.string.transfer_phase_profile
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                is TransferState.Sending -> {
                    val percent = if (transferState.totalBytes > 0) {
                        transferState.bytesSent * 100 / transferState.totalBytes
                    } else {
                        0
                    }
                    Text(
                        stringResource(
                            R.string.transfer_sending,
                            percent,
                            transferState.bytesSent,
                            transferState.totalBytes,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { transferState.bytesSent.toFloat() /
                            transferState.totalBytes.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = onCancelTransfer) {
                        Text(stringResource(R.string.cancel))
                    }
                }

                TransferState.Verifying -> Text(
                    stringResource(R.string.transfer_phase_verifying),
                    style = MaterialTheme.typography.bodyMedium,
                )

                TransferState.Success -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.transfer_done),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onDismissTransfer) { Text("✓") }
                }

                is TransferState.Error -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        transferState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onDismissTransfer) {
                        Text(stringResource(R.string.dismiss))
                    }
                }

                TransferState.Idle -> Unit
            }
        }
    }
}
