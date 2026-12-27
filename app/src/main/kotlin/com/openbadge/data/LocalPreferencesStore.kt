package com.openbadge.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.openbadge.core.protocol.transport.DiscoveredDevice
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** A badge the user has explicitly selected at least once. */
data class SavedBadge(
    val address: String,
    val advertisedName: String?,
    val alias: String?,
) {
    val displayName: String
        get() = alias?.takeIf(String::isNotBlank) ?: advertisedName ?: address
}

enum class ThemePreference { System, Light, Dark }
enum class LanguagePreference { System, Spanish, English }

data class LocalPreferences(
    val badges: List<SavedBadge> = emptyList(),
    val selectedBadgeAddress: String? = null,
    val theme: ThemePreference = ThemePreference.System,
    val language: LanguagePreference = LanguagePreference.System,
)

private val Context.openBadgePreferences: DataStore<Preferences> by preferencesDataStore(
    name = "openbadge_preferences",
)

/** Small offline preference store for saved badge identities and app options. */
@Singleton
class LocalPreferencesStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val dataStore = context.openBadgePreferences

    val preferences: Flow<LocalPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { values ->
            val badges = values[Keys.badgeAddresses].orEmpty()
                .sorted()
                .map { address ->
                    SavedBadge(
                        address = address,
                        advertisedName = values[nameKey(address)],
                        alias = values[aliasKey(address)],
                    )
                }
            LocalPreferences(
                badges = badges,
                selectedBadgeAddress = values[Keys.selectedBadgeAddress],
                theme = values[Keys.theme].toThemePreference(),
                language = values[Keys.language].toLanguagePreference(),
            )
        }

    suspend fun saveAndSelect(device: DiscoveredDevice) {
        dataStore.edit { values ->
            values[Keys.badgeAddresses] = values[Keys.badgeAddresses].orEmpty() + device.address
            device.name?.let { values[nameKey(device.address)] = it }
            values[Keys.selectedBadgeAddress] = device.address
        }
    }

    suspend fun selectBadge(address: String) {
        dataStore.edit { values ->
            if (address in values[Keys.badgeAddresses].orEmpty()) {
                values[Keys.selectedBadgeAddress] = address
            }
        }
    }

    suspend fun renameBadge(address: String, alias: String) {
        dataStore.edit { values ->
            if (address !in values[Keys.badgeAddresses].orEmpty()) return@edit
            val trimmed = alias.trim()
            if (trimmed.isEmpty()) values.remove(aliasKey(address))
            else values[aliasKey(address)] = trimmed
        }
    }

    suspend fun forgetBadge(address: String) {
        dataStore.edit { values ->
            values[Keys.badgeAddresses] = values[Keys.badgeAddresses].orEmpty() - address
            values.remove(nameKey(address))
            values.remove(aliasKey(address))
            if (values[Keys.selectedBadgeAddress] == address) {
                values.remove(Keys.selectedBadgeAddress)
            }
        }
    }

    suspend fun setTheme(theme: ThemePreference) {
        dataStore.edit { it[Keys.theme] = theme.name }
    }

    suspend fun setLanguage(language: LanguagePreference) {
        dataStore.edit { it[Keys.language] = language.name }
    }

    private fun nameKey(address: String) = stringPreferencesKey("badge_name_$address")
    private fun aliasKey(address: String) = stringPreferencesKey("badge_alias_$address")

    private object Keys {
        val badgeAddresses = stringSetPreferencesKey("badge_addresses")
        val selectedBadgeAddress = stringPreferencesKey("selected_badge_address")
        val theme = stringPreferencesKey("theme")
        val language = stringPreferencesKey("language")
    }
}

private fun String?.toThemePreference(): ThemePreference =
    ThemePreference.entries.firstOrNull { it.name == this } ?: ThemePreference.System

private fun String?.toLanguagePreference(): LanguagePreference =
    LanguagePreference.entries.firstOrNull { it.name == this } ?: LanguagePreference.System
