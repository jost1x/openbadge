package com.openbadge.ui.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openbadge.R
import com.openbadge.data.MediaAsset
import com.openbadge.data.TransferRecord
import com.openbadge.ui.components.SectionHeader
import java.text.DateFormat
import java.util.Date

@Composable
fun MediaLibrarySection(
    assets: List<MediaAsset>,
    history: List<TransferRecord>,
    cacheBytes: Long,
    onSelect: (MediaAsset) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDelete: (MediaAsset) -> Unit,
    onClearHistory: () -> Unit,
    onClearCache: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.library_title))
        Text(stringResource(R.string.library_storage, formatBytes(assets.sumOf(MediaAsset::sizeBytes))))
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                stringResource(R.string.library_cache_storage, formatBytes(cacheBytes)),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (cacheBytes > 0) TextButton(onClick = onClearCache) { Text(stringResource(R.string.library_clear_cache)) }
        }
        if (assets.isEmpty()) {
            Text(stringResource(R.string.library_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        assets.forEach { asset ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(asset.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(
                            stringResource(
                                if (asset.mimeType.startsWith("video/")) R.string.library_video_item else R.string.library_image_item,
                                formatBytes(asset.sizeBytes),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onSelect(asset) }) { Text(stringResource(R.string.library_use)) }
                    IconButton(onClick = { onToggleFavorite(asset.id) }) {
                        Icon(
                            if (asset.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = stringResource(if (asset.favorite) R.string.library_unfavorite else R.string.library_favorite),
                            tint = if (asset.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDelete(asset) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.library_delete))
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            SectionHeader(stringResource(R.string.history_title), modifier = Modifier.weight(1f))
            if (history.isNotEmpty()) TextButton(onClick = onClearHistory) { Text(stringResource(R.string.history_clear)) }
        }
        if (history.isEmpty()) {
            Text(stringResource(R.string.history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            history.take(8).forEach { record ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(record.mediaTitle, style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(
                                if (record.succeeded) R.string.history_success else R.string.history_failure,
                                record.badgeName ?: record.badgeAddress,
                            ),
                            color = if (record.succeeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(record.completedAt)), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024f * 1024f))
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}
