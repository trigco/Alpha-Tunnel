package com.alphatunnel.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alphatunnel.app.data.AppSettings
import com.alphatunnel.app.data.Profile
import com.alphatunnel.app.data.ProfileRepository
import com.alphatunnel.app.data.SettingsRepository
import com.alphatunnel.app.vpn.ConnectionCoordinator
import com.alphatunnel.app.vpn.LogStore
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Wrench
import kotlinx.coroutines.launch

private data class Destination(val label: String, val icon: ImageVector)

private val destinations = listOf(
    Destination("Home", Lucide.House),
    Destination("Profiles", Lucide.Server),
    Destination("Tools", Lucide.Wrench),
    Destination("Settings", Lucide.Settings)
)

/** Sentinel for "creating a new profile" vs editing an existing one. */
private sealed interface EditorTarget {
    data object New : EditorTarget
    data class Existing(val profile: Profile) : EditorTarget
}

@Composable
fun AppNav(
    profileRepository: ProfileRepository,
    settingsRepository: SettingsRepository,
    settings: AppSettings,
    coordinator: ConnectionCoordinator
) {
    val scope = rememberCoroutineScope()
    val profiles by profileRepository.profiles.collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedId by profileRepository.selectedId.collectAsStateWithLifecycle(initialValue = null)
    val connState by coordinator.state.collectAsState()
    var tab by remember { mutableStateOf(0) }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }
    var showLogs by remember { mutableStateOf(false) }

    editor?.let { target ->
        Surface(modifier = Modifier.fillMaxSize()) {
            ProfileEditorScreen(
                initial = (target as? EditorTarget.Existing)?.profile,
                onSave = { saved ->
                    scope.launch {
                        profileRepository.upsert(saved)
                        LogStore.log("PROFILE", "Saved profile ${saved.name}")
                    }
                    editor = null
                },
                onBack = { editor = null }
            )
        }
        return
    }

    if (showLogs) {
        Surface(modifier = Modifier.fillMaxSize()) {
            LogsScreen(onBack = { showLogs = false })
        }
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                destinations.forEachIndexed { index, dest ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { padding ->
        androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> HomeScreen(
                    profile = profiles.firstOrNull { it.id == selectedId },
                    state = connState,
                    coordinator = coordinator,
                    onOpenProfiles = { tab = 1 }
                )
                1 -> ProfilesScreen(
                    profiles = profiles,
                    selectedId = selectedId,
                    onSelect = { scope.launch { profileRepository.select(it.id) } },
                    onAdd = { editor = EditorTarget.New },
                    onEdit = { profile ->
                        if (profile.locked) {
                            LogStore.log("PROFILE", "Locked profiles cannot be edited")
                        } else {
                            editor = EditorTarget.Existing(profile)
                        }
                    },
                    onDelete = { profile ->
                        scope.launch {
                            profileRepository.delete(profile.id)
                            LogStore.log("PROFILE", "Deleted profile ${profile.name}")
                        }
                    },
                    onImport = { imported ->
                        scope.launch {
                            imported.forEach { profileRepository.upsert(it) }
                            LogStore.log("PROFILE", "Imported ${imported.size} profile(s)")
                        }
                    }
                )
                2 -> ToolsScreen(
                    onOpenLogs = { showLogs = true },
                    settings = settings,
                    onUpdateSettings = { transform -> scope.launch { settingsRepository.update(transform) } },
                    onApplyMtu = { mtu ->
                        scope.launch {
                            profiles.firstOrNull { it.id == selectedId }?.let { selected ->
                                profileRepository.upsert(selected.copy(mtu = mtu))
                                LogStore.log("TOOLS", "MTU $mtu applied to ${selected.name}")
                            }
                        }
                    },
                    onApplyResolver = { resolver ->
                        scope.launch {
                            profiles.firstOrNull { it.id == selectedId }?.let { selected ->
                                profileRepository.upsert(selected.copy(resolver = resolver))
                                LogStore.log("TOOLS", "Resolver $resolver applied to ${selected.name}")
                            }
                        }
                    }
                )
                else -> SettingsScreen(
                    settings = settings,
                    onUpdate = { transform -> scope.launch { settingsRepository.update(transform) } }
                )
            }
        }
    }
}
