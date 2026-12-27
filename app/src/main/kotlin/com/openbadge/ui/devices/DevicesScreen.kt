package com.openbadge.ui.devices

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openbadge.R
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.core.protocol.ImageAlgorithm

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
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { viewModel.onPermissionResult() }

    LaunchedEffect(Unit) {
        if (state.hasPermission) viewModel.startScan()
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.devices_title)) }) },
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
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
                        Button(onClick = { permissionLauncher.launch(BlePermissions.required()) }) {
                            Text(stringResource(R.string.permission_action))
                        }
                    }
                }
            } else {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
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

                if (state.devices.isEmpty() && state.scanning && state.profile == null) {
                    Text(
                        stringResource(R.string.no_devices),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.devices, key = { it.address }) { device ->
                        DeviceRow(
                            device = device,
                            enabled = state.connectingAddress == null && state.profile == null,
                            onClick = { viewModel.connect(device) },
                        )
                    }
                }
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
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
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
