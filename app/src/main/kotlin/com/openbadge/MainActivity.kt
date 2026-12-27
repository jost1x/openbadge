package com.openbadge

import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.openbadge.data.LanguagePreference
import com.openbadge.data.ThemePreference
import com.openbadge.core.designsystem.theme.OpenBadgeTheme
import com.openbadge.ui.devices.DevicesScreen
import com.openbadge.ui.settings.AppSettingsViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settingsViewModel: AppSettingsViewModel = hiltViewModel()
            val preferences by settingsViewModel.preferences.collectAsStateWithLifecycle()
            LaunchedEffect(preferences.language) {
                val tags = when (preferences.language) {
                    LanguagePreference.System -> ""
                    LanguagePreference.Spanish -> "es"
                    LanguagePreference.English -> "en"
                }
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags))
            }
            OpenBadgeTheme(
                darkTheme = when (preferences.theme) {
                    ThemePreference.System -> null
                    ThemePreference.Light -> false
                    ThemePreference.Dark -> true
                },
            ) {
                DevicesScreen(
                    preferences = preferences,
                    onThemeChange = settingsViewModel::setTheme,
                    onLanguageChange = settingsViewModel::setLanguage,
                    onSaveAndSelectBadge = { settingsViewModel.saveAndSelect(it) },
                    onRenameBadge = { address, alias -> settingsViewModel.renameBadge(address, alias) },
                    onForgetBadge = { settingsViewModel.forgetBadge(it) },
                )
            }
        }
    }
}
