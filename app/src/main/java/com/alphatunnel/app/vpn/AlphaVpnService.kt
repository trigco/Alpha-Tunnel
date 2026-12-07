package com.alphatunnel.app.vpn

import alphatun.Alphatun
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.alphatunnel.app.data.Profile
import com.alphatunnel.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Owns the TUN interface and the engines' lifecycle:
 * foreground notification -> establish TUN -> start engines (DNSTT + Xray,
 * or SSH) with real VpnService.protect on their sockets -> tun2socks ->
 * end-to-end probe. Only a probe-verified session becomes "Connected".
 */
class AlphaVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.alphatunnel.app.action.START"
        const val ACTION_STOP = "com.alphatunnel.app.action.STOP"
        const val EXTRA_PROFILE_JSON = "extra_profile_json"
        private const val CHANNEL_ID = "alpha_vpn"
        private const val NOTIFICATION_ID = 1001
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> intent.getStringExtra(EXTRA_PROFILE_JSON)?.let { startTunnel(it) }
            ACTION_STOP -> stopTunnel()
        }
        return START_STICKY
    }

    private fun startTunnel(profileJson: String) {
        scope.launch {
            try {
                val profile = json.decodeFromString(Profile.serializer(), profileJson)
                // Clear any previous session first: a leftover TUN would
                // swallow the new engines' sockets.
                teardown()
                ConnectionCoordinator.onConnecting(profile.name)
                startForeground(NOTIFICATION_ID, notification("Connecting to ${profile.name}…"))
                val mtu = profile.mtu ?: 1500
                val appSettings = SettingsRepository(applicationContext).settings.first()
                // Resolve the server address NOW, while the physical
                // network is still the default, and hand the IP to the
                // engines. Once the TUN is up, Xray's own DNS (UDP to
                // 1.1.1.1:53) has to cross the ISP — on his network port-53
                // traffic is intercepted and the dial hangs forever with
                // no error. The system resolver uses the carrier DNS and
                // answers fine (device log 2026-12-05 21:04 proved the
                // hang: repeated "dialing TCP to onhit…" and nothing else).
                val resolvedAddress = runCatching {
                    java.net.InetAddress.getAllByName(profile.address).firstOrNull()?.hostAddress
                }.getOrNull()
                if (!resolvedAddress.isNullOrBlank() && resolvedAddress != profile.address) {
                    LogStore.log("VPN", "Resolved ${profile.address} -> $resolvedAddress")
                }
                if (profile.sshPayload.proxyHost.isNotBlank()) {
                    runCatching { java.net.InetAddress.getAllByName(profile.sshPayload.proxyHost) }
                }
                // TUN first (the DarkTunnel order): protect() only works
                // against a live VPN interface — with the engines-first
                // order his phone answered protect()=false and the TUN
                // then killed the already-open SSH connection. Engine
                // sockets are protected (or bound to the physical network
                // as a fallback) so they bypass the TUN they feed.
                val builder = Builder()
                    .setSession("Alpha Tunnel")
                    .setMtu(mtu)
                    .addAddress("10.10.10.2", 32)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer(appSettings.dns1.ifBlank { "1.1.1.1" })
                if (appSettings.dns2.isNotBlank()) builder.addDnsServer(appSettings.dns2)
                // Exclude THIS app from the TUN at the OS level. Both
                // engines failed identically in TUN-first order on the
                // user's Vivo: their outbound sockets must bypass the
                // TUN, and VpnService.protect() does not hold there —
                // the sockets loop back into the tunnel and hang. With
                // the own app disallowed, every engine socket (Go/Xray
                // and Java/SSH alike, same UID) follows the physical
                // route by construction; tun2socks still forwards the
                // OTHER apps' traffic from the TUN fd into the SOCKS.
                val excluded = runCatching {
                    builder.addDisallowedApplication(packageName)
                    true
                }.getOrDefault(false)
                LogStore.log("TUN", "Own app excluded from TUN: $excluded")
                val pfd = builder.establish()
                    ?: throw IllegalStateException("Could not establish the VPN interface")
                tun = pfd
                LogStore.log(
                    "TUN",
                    "Interface up: 10.10.10.2/32, MTU $mtu, DNS ${appSettings.dns1.ifBlank { "1.1.1.1" }}" +
                        if (appSettings.dns2.isNotBlank()) " / ${appSettings.dns2}" else ""
                )
                EngineController.start(profile, { fd -> protect(fd) }, { socket -> protectSocket(socket) }, filesDir, resolvedAddress)
                Alphatun.startTun(pfd.fd, "127.0.0.1", XrayConfig.SOCKS_PORT)
                LogStore.log("TUN", "Traffic forwarding to SOCKS 127.0.0.1:${XrayConfig.SOCKS_PORT}")
                if (EngineController.probe()) {
                    ConnectionCoordinator.onConnected(profile.name)
                } else {
                    ConnectionCoordinator.onError("Tunnel is not responding — check the server and resolver")
                    teardown()
                }
            } catch (e: Exception) {
                ConnectionCoordinator.onError(e.message ?: "Failed to start")
                teardown()
            }
        }
    }

    /**
     * Protect a Java engine socket from the VPN. VpnService.protect is the
     * primary mechanism; if it refuses (seen on his Vivo), fall back to
     * binding the socket to the underlying physical network directly.
     */
    private fun protectSocket(socket: java.net.Socket): Boolean {
        if (protect(socket)) return true
        val manager = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val physical = manager.allNetworks.firstOrNull { network ->
            val caps = manager.getNetworkCapabilities(network)
            caps != null &&
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } ?: return false
        return runCatching { physical.bindSocket(socket) }.isSuccess
    }

    private fun stopTunnel() {
        scope.launch {
            teardown()
            ConnectionCoordinator.onDisconnected()
            stopSelf()
        }
    }

    private fun teardown() {
        runCatching { Alphatun.stopTun() }
        runCatching { EngineController.stop() }
        runCatching { tun?.close() }
        tun = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        runCatching { teardown() }
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "VPN connection", NotificationManager.IMPORTANCE_LOW)
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Alpha Tunnel")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()
    }
}
