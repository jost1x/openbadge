package com.openbadge.ui.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openbadge.R

@Composable
fun CreativeContentDialog(
    onDismiss: () -> Unit,
    onCreateText: (String) -> Unit,
    onCreateQr: (String) -> Unit,
    onCreatePattern: (PatternStyle) -> Unit,
) {
    var kind by remember { mutableStateOf(CreativeKind.Text) }
    var value by remember { mutableStateOf("") }
    var pattern by remember { mutableStateOf(PatternStyle.Checkerboard) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.create_badge_content)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CreativeKind.entries.forEach { option ->
                        TextButton(onClick = { kind = option }) {
                            Text(
                                stringResource(option.label),
                                color = if (kind == option) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (kind == CreativeKind.Text || kind == CreativeKind.Qr) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text(stringResource(if (kind == CreativeKind.Text) R.string.custom_text_label else R.string.qr_content_label)) },
                        supportingText = {
                            Text(stringResource(if (kind == CreativeKind.Text) R.string.custom_text_limit else R.string.qr_content_hint))
                        },
                        minLines = 2,
                    )
                } else {
                    PatternStyle.entries.forEach { option ->
                        TextButton(onClick = { pattern = option }) {
                            Text(
                                stringResource(option.label()),
                                color = if (pattern == option) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    when (kind) {
                        CreativeKind.Text -> onCreateText(value)
                        CreativeKind.Qr -> onCreateQr(value)
                        CreativeKind.Pattern -> onCreatePattern(pattern)
                    }
                },
                enabled = kind == CreativeKind.Pattern || value.isNotBlank(),
            ) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private enum class CreativeKind(val label: Int) {
    Text(R.string.creative_text),
    Qr(R.string.creative_qr),
    Pattern(R.string.creative_pattern),
}

private fun PatternStyle.label(): Int = when (this) {
    PatternStyle.Checkerboard -> R.string.pattern_checkerboard
    PatternStyle.Concentric -> R.string.pattern_concentric
    PatternStyle.Diagonal -> R.string.pattern_diagonal
}
