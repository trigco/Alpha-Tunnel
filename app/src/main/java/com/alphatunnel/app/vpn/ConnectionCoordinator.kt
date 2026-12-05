package com.alphatunnel.app.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val profileName: String) : ConnectionState
    data class Connected(val profileName: String, val sinceMillis: Long) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

/**
 * Single source of truth for connection state (Hydra pattern).
 * Engines plug in behind this coordinator; the UI only observes [state].
 * Phase 1: engine wiring (Xray / DNSTT / SSH) lands here.
 */
class ConnectionCoordinator {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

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
