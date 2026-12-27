package com.openbadge.ui.components

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openbadge.R

/** Shows the free byte count without implying an unknown total capacity. */
@Composable
fun StorageSpaceCard(freeBytes: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        StorageSpaceReadoutContent(
            freeBytes,
            Modifier.padding(14.dp),
            context,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
fun StorageSpaceReadout(freeBytes: Long, modifier: Modifier = Modifier) {
    StorageSpaceReadoutContent(
        freeBytes,
        modifier,
        LocalContext.current,
        MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StorageSpaceReadoutContent(
    freeBytes: Long,
    modifier: Modifier,
    context: android.content.Context,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.Storage, contentDescription = null, tint = contentColor)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.storage_free_title),
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
            )
            Text(
                Formatter.formatShortFileSize(context, freeBytes.coerceAtLeast(0)),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.storage_total_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
            )
        }
    }
}
