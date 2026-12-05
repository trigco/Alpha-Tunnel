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
    val dynamicColor: Boolean = false,
    /** DNS servers handed to the VPN interface — queries are forwarded through the tunnel to these. */
    val dns1: String = "1.1.1.1",
    val dns2: String = ""
)

class SettingsRepository(private val context: Context) {
    private val darkKey = booleanPreferencesKey("dark")
    private val amoledKey = booleanPreferencesKey("amoled")
    private val seedKey = stringPreferencesKey("seed")
    private val dynamicKey = booleanPreferencesKey("dynamic_color")
    private val dns1Key = stringPreferencesKey("dns1")
    private val dns2Key = stringPreferencesKey("dns2")

    private fun read(prefs: androidx.datastore.preferences.core.Preferences): AppSettings = AppSettings(
        dark = prefs[darkKey] ?: true,
        amoled = prefs[amoledKey] ?: true,
        seedName = prefs[seedKey] ?: "Emerald",
        dynamicColor = prefs[dynamicKey] ?: false,
        dns1 = prefs[dns1Key] ?: "1.1.1.1",
        dns2 = prefs[dns2Key] ?: ""
    )

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs -> read(prefs) }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val next = transform(read(prefs))
            prefs[darkKey] = next.dark
            prefs[amoledKey] = next.amoled
            prefs[seedKey] = next.seedName
            prefs[dynamicKey] = next.dynamicColor
            prefs[dns1Key] = next.dns1
            prefs[dns2Key] = next.dns2
        }
    }
}
