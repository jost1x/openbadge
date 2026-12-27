package com.openbadge.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openbadge.BuildConfig
import com.openbadge.R
import com.openbadge.data.LanguagePreference
import com.openbadge.data.LocalPreferences
import com.openbadge.data.ThemePreference
import com.openbadge.ui.components.SectionHeader

@Composable
fun SettingsScreen(
    preferences: LocalPreferences,
    onThemeChange: (ThemePreference) -> Unit,
    onLanguageChange: (LanguagePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionHeader(stringResource(R.string.settings_title))
        Card(Modifier.fillMaxWidth()) {
            Column {
                SettingsPickerRow(
                    icon = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                    title = stringResource(R.string.settings_appearance),
                    value = stringResource(preferences.theme.labelResource()),
                    options = ThemePreference.entries,
                    optionLabel = { stringResource(it.labelResource()) },
                    onSelect = onThemeChange,
                )
                SettingsPickerRow(
                    icon = { Icon(Icons.Outlined.Language, contentDescription = null) },
                    title = stringResource(R.string.settings_language),
                    value = stringResource(preferences.language.labelResource()),
                    options = LanguagePreference.entries,
                    optionLabel = { stringResource(it.labelResource()) },
                    onSelect = onLanguageChange,
                )
                SettingsActionRow(
                    icon = { Icon(Icons.Outlined.Notifications, contentDescription = null) },
                    title = stringResource(R.string.settings_notifications),
                    subtitle = stringResource(R.string.settings_notifications_subtitle),
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    },
                )
            }
        }

        SectionHeader(stringResource(R.string.settings_privacy_section))
        Card(Modifier.fillMaxWidth()) {
            SettingsActionRow(
                icon = { Icon(Icons.Outlined.PrivacyTip, contentDescription = null) },
                title = stringResource(R.string.settings_offline_title),
                subtitle = stringResource(R.string.settings_offline_subtitle),
            )
        }

        SectionHeader(stringResource(R.string.settings_about_section))
        Card(Modifier.fillMaxWidth()) {
            SettingsActionRow(
                icon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                title = stringResource(R.string.app_name),
                subtitle = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
            )
        }
    }
}

@Composable
private fun <T> SettingsPickerRow(
    icon: @Composable () -> Unit,
    title: String,
    value: String,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("⌄", color = MaterialTheme.colorScheme.onSurfaceVariant)
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        icon()
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ThemePreference.labelResource(): Int = when (this) {
    ThemePreference.System -> R.string.settings_theme_system
    ThemePreference.Light -> R.string.settings_theme_light
    ThemePreference.Dark -> R.string.settings_theme_dark
}

@Composable
private fun LanguagePreference.labelResource(): Int = when (this) {
    LanguagePreference.System -> R.string.settings_language_system
    LanguagePreference.Spanish -> R.string.settings_language_spanish
    LanguagePreference.English -> R.string.settings_language_english
}
