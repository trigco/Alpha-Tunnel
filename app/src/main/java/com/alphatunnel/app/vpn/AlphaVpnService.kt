package com.alphatunnel.app.vpn

import android.content.Intent
import android.net.VpnService

/**
 * TUN service boundary. Phase 1 wires the real tunnel here:
 * Builder (routes, per-app filter, MTU) + engine start/stop via the coordinator.
 */
class AlphaVpnService : VpnService() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // TODO(Phase 1): establish TUN, start selected engine, post foreground notification.
        return START_STICKY
    }

    override fun onRevoke() {
        // TODO(Phase 1): stop engine, tear down TUN.
        super.onRevoke()
    }
}
