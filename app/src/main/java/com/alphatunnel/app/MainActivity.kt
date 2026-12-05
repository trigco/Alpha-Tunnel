package com.alphatunnel.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alphatunnel.app.data.AppSettings
import com.alphatunnel.app.data.ProfileRepository
import com.alphatunnel.app.data.SettingsRepository
import com.alphatunnel.app.theme.AlphaTunnelTheme
import com.alphatunnel.app.theme.SeedColor
import com.alphatunnel.app.ui.AppNav
import com.alphatunnel.app.vpn.ConnectionCoordinator
import com.alphatunnel.app.vpn.LogStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        LogStore.log("APP", "Alpha Tunnel started")
        setContent {
            val profileRepository = remember { ProfileRepository(applicationContext) }
            val settingsRepository = remember { SettingsRepository(applicationContext) }
            val coordinator = remember { ConnectionCoordinator() }
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val seed = SeedColor.entries.firstOrNull { it.label == settings.seedName } ?: SeedColor.Emerald
            AlphaTunnelTheme(
                darkTheme = settings.dark,
                amoled = settings.amoled,
                seed = seed,
                dynamicColor = settings.dynamicColor
            ) {
                AppNav(profileRepository, settingsRepository, settings, coordinator)
            }
        }
    }
}
