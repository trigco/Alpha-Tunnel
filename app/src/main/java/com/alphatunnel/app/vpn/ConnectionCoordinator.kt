package com.alphatunnel.app.vpn

import android.content.Context
import android.content.Intent
import com.alphatunnel.app.data.Profile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val profileName: String) : ConnectionState
    data class Connected(val profileName: String, val sinceMillis: Long) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

/**
 * Single source of truth for connection state (Hydra pattern), as a
 * process-wide singleton: the state survives activity recreation and always
 * matches the engines, which are process-global too. The actual work runs in
 * [AlphaVpnService]; this coordinator only routes intents and holds state.
 */
object ConnectionCoordinator {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }

    fun connect(context: Context, profile: Profile) {
        val current = _state.value
        if (current is ConnectionState.Connecting || current is ConnectionState.Connected) return
        _state.value = ConnectionState.Connecting(profile.name)
        LogStore.log("VPN", "Connecting to ${profile.name} (${profile.protocol})…")
        val intent = Intent(context, AlphaVpnService::class.java).apply {
            action = AlphaVpnService.ACTION_START
            putExtra(AlphaVpnService.EXTRA_PROFILE_JSON, json.encodeToString(Profile.serializer(), profile))
        }
        context.startService(intent)
    }

    fun disconnect(context: Context) {
        val intent = Intent(context, AlphaVpnService::class.java).apply {
            action = AlphaVpnService.ACTION_STOP
        }
        context.startService(intent)
        _state.value = ConnectionState.Disconnected
    }

    fun onConnecting(profileName: String) {
        _state.value = ConnectionState.Connecting(profileName)
    }

    fun onConnected(profileName: String) {
        _state.value = ConnectionState.Connected(profileName, System.currentTimeMillis())
        LogStore.log("VPN", "Connected: $profileName")
    }

    fun onError(message: String) {
        _state.value = ConnectionState.Error(message)
        LogStore.log("VPN", "Connect failed: $message")
    }

    fun onDisconnected() {
        _state.value = ConnectionState.Disconnected
        LogStore.log("VPN", "Disconnected")
    }
}
