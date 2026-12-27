package com.openbadge.ui.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.openbadge.R
import com.openbadge.core.protocol.ImageAlgorithm
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.data.LocalPreferences
import com.openbadge.data.SavedBadge
import com.openbadge.transfer.TransferState
import com.openbadge.ui.components.SectionHeader

@Composable
fun DeviceScreen(
    state: DevicesViewModel.UiState,
    preferences: LocalPreferences,
    transferState: TransferState,
    onScan: () -> Unit,
    onSelectBadge: (DiscoveredDevice) -> Unit,
    onRenameBadge: (String, String) -> Unit,
    onForgetBadge: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var configuredBadge by remember { mutableStateOf<SavedBadge?>(null) }
    var badgeToForget by remember { mutableStateOf<SavedBadge?>(null) }
    val busy = transferState is TransferState.Sending ||
        transferState is TransferState.Running ||
        transferState is TransferState.Verifying

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionHeader(stringResource(R.string.my_badges_title))
                Text(
                    stringResource(if (state.scanning) R.string.scanning else R.string.badge_choose_target),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onScan, enabled = !busy) {
                Icon(
                    imageVector = if (state.scanning) Icons.Outlined.Close
                    else Icons.AutoMirrored.Outlined.BluetoothSearching,
                    contentDescription = stringResource(
                        if (state.scanning) R.string.stop_scan else R.string.scan_for_badges,
                    ),
                )
            }
        }

        if (!state.hasPermission) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.permission_needed_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.permission_needed_body), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onRequestPermission) { Text(stringResource(R.string.permission_action)) }
                }
            }
        } else {
            state.error?.let { message ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Text(
                        message,
                        modifier = Modifier.padding(14.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            state.connectingAddress?.let { address ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.connecting, address), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            val orderedBadges = preferences.badges.sortedBy {
                if (it.address == preferences.selectedBadgeAddress) 0 else 1
            }
            if (orderedBadges.isNotEmpty()) {
                SectionHeader(stringResource(R.string.saved_badges_section))
                orderedBadges.forEach { badge ->
                    val nearby = state.devices.takeIf { state.scanning }
                        ?.firstOrNull { it.address == badge.address }
                    val profile = state.profile?.takeIf { it.device.address == badge.address }
                    BadgeCard(
                        badge = badge,
                        isSelected = preferences.selectedBadgeAddress == badge.address,
                        isConnected = profile != null,
                        isConnecting = state.connectingAddress == badge.address,
                        isNearby = nearby != null,
                        signalStrength = nearby?.rssi,
                        profileSummary = profile?.let { profileSummary(it.dialInfo, it.remainSpaceBytes) },
                        onSelect = {
                            if (!busy) onSelectBadge(
                                DiscoveredDevice(
                                    address = badge.address,
                                    name = badge.advertisedName ?: badge.alias,
                                    rssi = nearby?.rssi ?: 0,
                                ),
                            )
                        },
                        onConfigure = { configuredBadge = badge },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            val savedAddresses = preferences.badges.mapTo(mutableSetOf()) { it.address }
            val nearbyBadges = if (state.scanning) {
                state.devices.filterNot { it.address in savedAddresses }
            } else {
                emptyList()
            }
            if (nearbyBadges.isNotEmpty()) {
                SectionHeader(stringResource(R.string.badges_nearby_section))
                nearbyBadges.forEach { device ->
                    NearbyBadgeCard(
                        device = device,
                        enabled = !busy && state.connectingAddress == null,
                        onSelect = { onSelectBadge(device) },
                    )
                }
            } else if (orderedBadges.isEmpty() && state.hasPermission) {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (state.scanning) {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.searching_for_badges), style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Icon(Icons.Outlined.DevicesOther, contentDescription = null)
                            Text(stringResource(R.string.no_devices), style = MaterialTheme.typography.bodyMedium)
                        }
                        OutlinedButton(onClick = onScan) {
                            Text(stringResource(if (state.scanning) R.string.stop_scan else R.string.scan_for_badges))
                        }
                    }
                }
            }

            state.profile?.let { profile ->
                if (preferences.selectedBadgeAddress == profile.device.address) {
                    ProfileCard(profile = profile, onDisconnect = onDisconnect)
                }
            }
        }
    }

    configuredBadge?.let { badge ->
        var alias by rememberSaveable(badge.address) { mutableStateOf(badge.alias.orEmpty()) }
        AlertDialog(
            onDismissRequest = { configuredBadge = null },
            title = { Text(stringResource(R.string.configure_badge, badge.displayName)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = alias,
                        onValueChange = { alias = it.take(40) },
                        label = { Text(stringResource(R.string.badge_alias_label)) },
                        supportingText = { Text(stringResource(R.string.badge_alias_help)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    Text(
                        stringResource(R.string.badge_mac, badge.address),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                    Text(stringResource(R.string.badge_profile_on_connect), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        badgeToForget = badge
                        configuredBadge = null
                    }) {
                        Text(stringResource(R.string.forget_badge), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameBadge(badge.address, alias)
                    configuredBadge = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { configuredBadge = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    badgeToForget?.let { badge ->
        AlertDialog(
            onDismissRequest = { badgeToForget = null },
            title = { Text(stringResource(R.string.forget_badge_title)) },
            text = { Text(stringResource(R.string.forget_badge_confirmation, badge.displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    onForgetBadge(badge.address)
                    badgeToForget = null
                }) { Text(stringResource(R.string.forget_badge)) }
            },
            dismissButton = {
                TextButton(onClick = { badgeToForget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun NearbyBadgeCard(
    device: DiscoveredDevice,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onSelect,
        enabled = enabled,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.DevicesOther, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(device.name ?: stringResource(R.string.unknown_device), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.badge_mac, device.address), style = MaterialTheme.typography.labelSmall)
            }
            Text("${device.rssi} dBm", style = MaterialTheme.typography.labelSmall)
            Icon(Icons.Outlined.AddCircleOutline, contentDescription = stringResource(R.string.add_badge))
        }
    }
}

@Composable
private fun ProfileCard(
    profile: DevicesViewModel.DeviceProfile,
    onDisconnect: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionHeader(stringResource(R.string.badge_profile_section), Modifier.weight(1f))
                TextButton(onClick = onDisconnect) { Text(stringResource(R.string.disconnect)) }
            }
            profile.dialInfo?.let { dial ->
                Text(stringResource(R.string.profile_dimensions, dial.width, dial.height))
                Text(stringResource(R.string.profile_algorithm, algorithmLabel(dial.imageAlgorithm)))
                if (dial.shortPkgLength > 0) Text(stringResource(R.string.profile_chunk, dial.shortPkgLength))
            } ?: Text(stringResource(R.string.profile_no_dial_info), color = MaterialTheme.colorScheme.error)
            profile.remainSpaceBytes?.let { Text(stringResource(R.string.profile_free, it)) }
        }
    }
}

@Composable
private fun profileSummary(dialInfo: com.openbadge.core.protocol.DialInfo?, freeSpaceBytes: Long?): String? {
    if (dialInfo == null) return null
    return if (freeSpaceBytes != null) {
        stringResource(R.string.badge_profile_summary, dialInfo.width, dialInfo.height, freeSpaceBytes)
    } else {
        stringResource(R.string.badge_dimensions_summary, dialInfo.width, dialInfo.height)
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
