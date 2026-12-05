package com.alphatunnel.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

data class AppSettings(
    val dark: Boolean = true,
    val amoled: Boolean = true,
    val seedName: String = "Emerald",
    val dynamicColor: Boolean = false
)

class SettingsRepository(private val context: Context) {
    private val darkKey = booleanPreferencesKey("dark")
    private val amoledKey = booleanPreferencesKey("amoled")
    private val seedKey = stringPreferencesKey("seed")
    private val dynamicKey = booleanPreferencesKey("dynamic_color")

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            dark = prefs[darkKey] ?: true,
            amoled = prefs[amoledKey] ?: true,
            seedName = prefs[seedKey] ?: "Emerald",
            dynamicColor = prefs[dynamicKey] ?: false
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val next = transform(
                AppSettings(
                    dark = prefs[darkKey] ?: true,
                    amoled = prefs[amoledKey] ?: true,
                    seedName = prefs[seedKey] ?: "Emerald",
                    dynamicColor = prefs[dynamicKey] ?: false
                )
            )
            prefs[darkKey] = next.dark
            prefs[amoledKey] = next.amoled
            prefs[seedKey] = next.seedName
            prefs[dynamicKey] = next.dynamicColor
        }
    }
}
