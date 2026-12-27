package com.openbadge.ui.media

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import com.openbadge.R
import com.openbadge.core.protocol.DialInfo
import com.openbadge.data.SavedBadge
import com.openbadge.data.MediaAsset
import com.openbadge.data.TransferRecord
import com.openbadge.transfer.TransferState
import com.openbadge.transfer.CropRegion
import com.openbadge.ui.components.SectionHeader
import com.openbadge.ui.components.StorageSpaceCard
import com.openbadge.ui.devices.DevicesViewModel

@Composable
fun MediaScreen(
    selectedBadge: SavedBadge?,
    dialInfo: DialInfo?,
    freeSpaceBytes: Long?,
    isConnecting: Boolean,
    imageState: DevicesViewModel.ImageState,
    videoSelection: DevicesViewModel.VideoSelection?,
    transferState: TransferState,
    mediaAssets: List<MediaAsset>,
    transferHistory: List<TransferRecord>,
    preparedCacheBytes: Long,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onVideoSegmentChanged: (Int, Int) -> Unit,
    onPrepareVideo: () -> Unit,
    onConnectSelected: () -> Unit,
    onOpenDevices: () -> Unit,
    onSend: () -> Unit,
    onCancelTransfer: () -> Unit,
    onDismissTransfer: () -> Unit,
    onSelectAsset: (MediaAsset) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDeleteAsset: (MediaAsset) -> Unit,
    onClearHistory: () -> Unit,
    onClearPreparedCache: () -> Unit,
    onCreateText: (String) -> Unit,
    onCreateQr: (String) -> Unit,
    onCreatePattern: (PatternStyle) -> Unit,
    onApplyCrop: (String, CropRegion) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionHeader(stringResource(R.string.media_prepare_title))
        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.DevicesOther, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(
                        selectedBadge?.displayName ?: stringResource(R.string.no_badge_selected),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        selectedBadge?.let { stringResource(R.string.badge_mac, it.address) }
                            ?: stringResource(R.string.select_badge_before_media),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (dialInfo != null) {
                        Text(
                            stringResource(R.string.badge_dimensions_summary, dialInfo.width, dialInfo.height),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                TextButton(onClick = onOpenDevices) { Text(stringResource(R.string.change_badge)) }
            }
        }

        freeSpaceBytes?.let { StorageSpaceCard(it) }

        if (selectedBadge == null) {
            EmptyMediaState(onOpenDevices = onOpenDevices)
        } else if (dialInfo == null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isConnecting) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.connecting_badge_for_profile))
                    } else {
                        Text(stringResource(R.string.badge_not_connected_for_media))
                        Button(onClick = onConnectSelected) { Text(stringResource(R.string.connect_badge)) }
                    }
                }
            }
        } else {
            MediaComposer(
                imageState = imageState,
                videoSelection = videoSelection,
                transferState = transferState,
                dial = dialInfo,
                onPickImage = onPickImage,
                onPickVideo = onPickVideo,
                onVideoSegmentChanged = onVideoSegmentChanged,
                onPrepareVideo = onPrepareVideo,
                onSend = onSend,
                onCancelTransfer = onCancelTransfer,
                onDismissTransfer = onDismissTransfer,
                onCreateText = onCreateText,
                onCreateQr = onCreateQr,
                onCreatePattern = onCreatePattern,
                onApplyCrop = onApplyCrop,
            )
        }

        MediaLibrarySection(
            assets = mediaAssets,
            history = transferHistory,
            cacheBytes = preparedCacheBytes,
            onSelect = onSelectAsset,
            onToggleFavorite = onToggleFavorite,
            onDelete = onDeleteAsset,
            onClearHistory = onClearHistory,
            onClearCache = onClearPreparedCache,
        )
    }
}

@Composable
private fun EmptyMediaState(onOpenDevices: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.DevicesOther, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.select_badge_before_media), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onOpenDevices) { Text(stringResource(R.string.open_badge_list)) }
        }
    }
}

@Composable
private fun MediaComposer(
    imageState: DevicesViewModel.ImageState,
    videoSelection: DevicesViewModel.VideoSelection?,
    transferState: TransferState,
    dial: DialInfo,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onVideoSegmentChanged: (Int, Int) -> Unit,
    onPrepareVideo: () -> Unit,
    onSend: () -> Unit,
    onCancelTransfer: () -> Unit,
    onDismissTransfer: () -> Unit,
    onCreateText: (String) -> Unit,
    onCreateQr: (String) -> Unit,
    onCreatePattern: (PatternStyle) -> Unit,
    onApplyCrop: (String, CropRegion) -> Unit,
) {
    val busy = transferState is TransferState.Sending ||
        transferState is TransferState.Running ||
        transferState is TransferState.Verifying
    var showCropEditor by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(stringResource(R.string.media_source_section))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickImage, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.pick_image), modifier = Modifier.padding(start = 6.dp))
            }
            OutlinedButton(onClick = onPickVideo, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.pick_video), modifier = Modifier.padding(start = 6.dp))
            }
        }
        var showCreator by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { showCreator = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.create_badge_content))
        }
        if (showCreator) {
            CreativeContentDialog(
                onDismiss = { showCreator = false },
                onCreateText = { showCreator = false; onCreateText(it) },
                onCreateQr = { showCreator = false; onCreateQr(it) },
                onCreatePattern = { showCreator = false; onCreatePattern(it) },
            )
        }

        videoSelection?.let { selection ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            stringResource(R.string.video_segment_range, selection.startMs / 1_000, selection.endMs / 1_000),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    RangeSlider(
                        value = (selection.startMs / 1_000f)..(selection.endMs / 1_000f),
                        onValueChange = { range ->
                            onVideoSegmentChanged((range.start * 1_000).toInt(), (range.endInclusive * 1_000).toInt())
                        },
                        valueRange = 0f..(selection.durationMs / 1_000f),
                        enabled = !busy,
                    )
                    Text(
                        stringResource(R.string.video_segment_limit, 8),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onPrepareVideo,
                        enabled = !busy && imageState !is DevicesViewModel.ImageState.Preparing,
                    ) { Text(stringResource(R.string.prepare_video)) }
                }
            }
        }

        when (imageState) {
            DevicesViewModel.ImageState.None -> Unit
            DevicesViewModel.ImageState.Preparing -> {
                Text(stringResource(R.string.preparing_image), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is DevicesViewModel.ImageState.Error -> {
                Text(imageState.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            is DevicesViewModel.ImageState.Ready -> {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BadgePreview(
                            frames = imageState.previewFrames,
                            dialAspectRatio = dial.width.toFloat() / dial.height,
                            animated = imageState.isAnimation,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        )
                        if (!imageState.isAnimation) {
                            OutlinedButton(
                                onClick = { showCropEditor = true },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.crop_edit)) }
                            if (showCropEditor) {
                                ImageCropDialog(
                                    preview = imageState.preview,
                                    dialAspectRatio = dial.width.toFloat() / dial.height,
                                    initialCrop = imageState.cropRegion,
                                    onDismiss = { showCropEditor = false },
                                    onApply = { region ->
                                        showCropEditor = false
                                        onApplyCrop(imageState.mediaAssetId, region)
                                    },
                                )
                            }
                        }
                        Text(
                            stringResource(
                                if (imageState.isAnimation) R.string.animation_ready else R.string.image_ready,
                                imageState.sizeKb,
                                imageState.frameCount,
                                dial.width,
                                dial.height,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = onSend, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.send))
                        }
                    }
                }
            }
        }
        TransferStatus(
            transferState = transferState,
            onCancel = onCancelTransfer,
            onDismiss = onDismissTransfer,
        )
    }
}

@Composable
private fun BadgePreview(
    frames: List<android.graphics.Bitmap>,
    dialAspectRatio: Float,
    animated: Boolean,
    modifier: Modifier = Modifier,
) {
    var frameIndex by remember { mutableStateOf(0) }
    val animationActive = animated && frames.size > 1
    LaunchedEffect(frames, animationActive) {
        frameIndex = 0
        if (animationActive) {
            while (true) {
                delay(160)
                frameIndex = (frameIndex + 1) % frames.size
            }
        }
    }
    Column(
        modifier = modifier
            .width(220.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .width(180.dp)
                .aspectRatio(dialAspectRatio.coerceIn(0.35f, 2.8f))
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black),
        ) {
            Image(
                bitmap = frames[frameIndex].asImageBitmap(),
                contentDescription = stringResource(R.string.prepared_media_preview),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Text(
            stringResource(if (animationActive) R.string.preview_animation_loop else R.string.preview_badge_screen),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TransferStatus(
    transferState: TransferState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (transferState) {
        is TransferState.Running -> {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            when (transferState.label) {
                                com.openbadge.transfer.SetupPhase.Connecting -> R.string.transfer_phase_connecting
                                com.openbadge.transfer.SetupPhase.ReadingProfile -> R.string.transfer_phase_profile
                            },
                        ),
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
        is TransferState.Sending -> {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val percent = if (transferState.totalBytes > 0) transferState.bytesSent * 100 / transferState.totalBytes else 0
                    Text(stringResource(R.string.transfer_sending, percent, transferState.bytesSent, transferState.totalBytes))
                    LinearProgressIndicator(
                        progress = { transferState.bytesSent.toFloat() / transferState.totalBytes.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
        TransferState.Verifying -> Text(stringResource(R.string.transfer_phase_verifying))
        TransferState.Success -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.transfer_done), color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
        }
        is TransferState.Error -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(transferState.message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
        }
        TransferState.Idle -> Unit
    }
}
