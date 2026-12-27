package com.openbadge.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.data.LanguagePreference
import com.openbadge.data.LocalPreferences
import com.openbadge.data.LocalPreferencesStore
import com.openbadge.data.ThemePreference
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AppSettingsViewModel @Inject constructor(
    private val preferencesStore: LocalPreferencesStore,
) : ViewModel() {

    val preferences: StateFlow<LocalPreferences> = preferencesStore.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LocalPreferences(),
    )

    fun saveAndSelect(device: DiscoveredDevice) = viewModelScope.launch {
        preferencesStore.saveAndSelect(device)
    }

    fun selectBadge(address: String) = viewModelScope.launch {
        preferencesStore.selectBadge(address)
    }

    fun renameBadge(address: String, alias: String) = viewModelScope.launch {
        preferencesStore.renameBadge(address, alias)
    }

    fun forgetBadge(address: String) = viewModelScope.launch {
        preferencesStore.forgetBadge(address)
    }

    fun setTheme(theme: ThemePreference) = viewModelScope.launch {
        preferencesStore.setTheme(theme)
    }

    fun setLanguage(language: LanguagePreference) = viewModelScope.launch {
        preferencesStore.setLanguage(language)
    }
}
