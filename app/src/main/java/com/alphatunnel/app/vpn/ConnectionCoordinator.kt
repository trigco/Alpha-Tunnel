package com.alphatunnel.app.vpn

import com.alphatunnel.app.data.Profile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val profileName: String) : ConnectionState
    data class Connected(val profileName: String, val sinceMillis: Long) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

/**
 * Single source of truth for connection state (Hydra pattern).
 * The UI only observes [state]; [connect]/[disconnect] drive the real
 * engines (DNSTT pipe + Xray core) on a background dispatcher.
 */
class ConnectionCoordinator {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun connect(profile: Profile) {
        if (_state.value is ConnectionState.Connecting || _state.value is ConnectionState.Connected) return
        _state.value = ConnectionState.Connecting(profile.name)
        LogStore.log("VPN", "Connecting to ${profile.name} (${profile.protocol})…")
        scope.launch {
            try {
                EngineController.start(profile)
                _state.value = ConnectionState.Connected(profile.name, System.currentTimeMillis())
                LogStore.log("VPN", "Connected: ${profile.name}")
            } catch (e: Exception) {
                val message = e.message ?: "Connection failed"
                _state.value = ConnectionState.Error(message)
                LogStore.log("VPN", "Connect failed: $message")
            }
        }
    }

    fun disconnect() {
        scope.launch {
            runCatching { EngineController.stop() }
            _state.value = ConnectionState.Disconnected
            LogStore.log("VPN", "Disconnected")
        }
    }

    fun onConnecting(profileName: String) {
        _state.value = ConnectionState.Connecting(profileName)
    }

    fun onConnected(profileName: String) {
        _state.value = ConnectionState.Connected(profileName, System.currentTimeMillis())
    }

    fun onError(message: String) {
        _state.value = ConnectionState.Error(message)
    }

    fun onDisconnected() {
        _state.value = ConnectionState.Disconnected
    }
}
