package com.alphatunnel.app.vpn

import alphatun.Alphatun
import com.alphatunnel.app.data.Profile
import com.alphatunnel.app.data.Protocol
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import libXray.LibXray
import org.json.JSONObject

/**
 * Starts and stops the real engines inside the combined Go runtime
 * (alphatun = DNSTT + tun2socks, libXray = Xray core) plus the Kotlin SSH
 * engine. Socket protection is delegated to the VpnService, so engine
 * sockets bypass the TUN interface once it is up.
 */
object EngineController {

    @Volatile
    private var protector: (Int) -> Boolean = { true }

    @Volatile
    private var initialized = false

    @Volatile
    private var protectFailures = 0

    @Volatile
    var sessionActive = false
        private set

    @Volatile
    private var logTailRunning = false
    private var logTailThread: Thread? = null

    /**
     * Route Xray's own log into a file inside the app sandbox and tail it
     * into the Logs screen. Without this, every failure inside the core
     * (DNS, dial, TLS) is invisible and connections fail silently.
     */
    private fun startXrayLogTail(logDir: File, configJson: String): String {
        val file = File(logDir, "xray-core.log")
        runCatching { if (file.exists()) file.delete() }
        val root = JSONObject(configJson)
        root.put(
            "log",
            JSONObject()
                .put("loglevel", "info")
                .put("error", file.absolutePath)
        )
        logTailRunning = true
        logTailThread = Thread {
            var offset = 0L
            while (logTailRunning) {
                try {
                    if (file.exists() && file.length() > offset) {
                        RandomAccessFile(file, "r").use { raf ->
                            raf.seek(offset)
                            while (true) {
                                val line = raf.readLine() ?: break
                                offset = raf.filePointer
                                val text = line.trim()
                                if (text.isNotEmpty()) {
                                    LogStore.log("XRAY", text.take(300))
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                try {
                    Thread.sleep(700)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }
        return root.toString()
    }

    private fun stopXrayLogTail() {
        logTailRunning = false
        logTailThread?.interrupt()
        logTailThread = null
    }

    private fun guardedProtect(fd: Int): Boolean {
        val ok = protector(fd)
        if (!ok && protectFailures < 3) {
            protectFailures++
            LogStore.log("VPN", "protect() failed for an engine socket — its traffic may enter the TUN")
        }
        return ok
    }

    private fun ensureInit() {
        if (initialized) return
        initialized = true
        Alphatun.setLogger { msg ->
            // DNSTT logs every smux stream opening/closing — pure noise in
            // the Logs screen; session-level lines are the useful ones.
            // tun2socks lines share this Go logger but are NOT DNSTT — they
            // get their own tag so a plain Xray profile never looks like
            // DNSTT started.
            when {
                msg.startsWith("begin stream") || msg.startsWith("end stream") -> Unit
                msg.startsWith("tun ") -> LogStore.log("TUN", msg)
                else -> LogStore.log("DNSTT", msg)
            }
        }
        Alphatun.setProtector { fd -> guardedProtect(fd) }
        LibXray.registerDialerController { fd -> guardedProtect(fd.toInt()) }
        LibXray.registerListenerController { fd -> guardedProtect(fd.toInt()) }
        // Android has no /etc/resolv.conf: without this, Go's process
        // resolver cannot resolve ANY domain (Xray server addresses, DNSTT
        // DoH hostnames) — direct Xray profiles with a domain address
        // could never connect. The server must be an IP endpoint WITH a
        // port ("1.1.1.1:53"); its sockets are protected through the same
        // dialer controller. Per the libXray docs: SetDNS before runXray,
        // ResetDNS after stop.
        runCatching { LibXray.setDNS({ fd -> guardedProtect(fd.toInt()) }, "1.1.1.1:53") }
            .onFailure { LogStore.log("XRAY", "setDNS failed: ${it.message}") }
            .onSuccess { LogStore.log("XRAY", "DNS resolver set (1.1.1.1:53, protected)") }
    }

    private fun invoke(method: String, payload: JSONObject? = null): JSONObject {
        val request = JSONObject()
            .put("apiVersion", 3)
            .put("method", method)
        if (payload != null) request.put("payload", payload)
        val raw = LibXray.invoke(request.toString())
        return JSONObject(raw ?: """{"success":false,"error":"empty response"}""")
    }

    /**
     * Idempotent start: any leftover engine from a previous session is
     * stopped first, so a re-tap never fails with "already running".
     * [protectFd] protects Go engine sockets, [protectSocket] protects
     * Java sockets (SSH) — both are the VpnService's protect.
     */
    fun start(profile: Profile, protectFd: (Int) -> Boolean, protectSocket: (java.net.Socket) -> Boolean, logDir: File? = null, resolvedAddress: String? = null) {
        protector = protectFd
        ensureInit()
        stopEngines()
        sessionActive = true

        if (XrayConfig.needsTunnel(profile)) {
            val resolver = profile.resolver.ifBlank { "https://dns.google/dns-query" }
            Alphatun.startDnstt(
                profile.domain,
                profile.publicKey,
                resolver,
                "127.0.0.1:${XrayConfig.DNSTT_PORT}"
            )
            LogStore.log("VPN", "DNSTT pipe up: ${profile.domain} via $resolver")
        }

        if (profile.protocol == Protocol.SSH) {
            SshEngine.start(profile, protectSocket)
            return
        }

        val summary = buildString {
            append("${profile.protocol} ${profile.address}:${profile.port}")
            append(" · ${profile.stream.transport}")
            if (profile.stream.security != com.alphatunnel.app.data.StreamSecurity.NONE) {
                append(" + ${profile.stream.security}")
                if (profile.stream.sni.isNotBlank()) append(" (SNI ${profile.stream.sni})")
            }
        }
        LogStore.log("XRAY", "Starting Xray core: $summary")
        var config = XrayConfig.build(profile, resolvedAddress)
        if (logDir != null) config = startXrayLogTail(logDir, config)
        val response = invoke("runXray", JSONObject().put("xrayJson", config))
        if (!response.optBoolean("success")) {
            throw IllegalStateException(response.optString("error").ifBlank { "Xray failed to start" })
        }
        val state = runCatching { invoke("getXrayState") }.getOrNull()
        if (state?.optBoolean("success") == true) {
            LogStore.log("XRAY", "Xray core is active and running")
        } else {
            LogStore.log("XRAY", "Xray core started (state check unavailable)")
        }
    }

    private fun stopEngines() {
        runCatching { invoke("stopXray") }
        stopXrayLogTail()
        runCatching { LibXray.resetDNS() }
        runCatching { Alphatun.stopDnstt() }
        runCatching { SshEngine.stop() }
    }

    fun stop() {
        sessionActive = false
        stopEngines()
        LogStore.log("VPN", "Engines stopped")
    }

    /**
     * Real end-to-end check through the local SOCKS proxy: only a tunnel
     * that actually answers earns the "Connected" state.
     */
    fun probe(): Boolean {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfig.SOCKS_PORT))
        repeat(3) { attempt ->
            if (!sessionActive) return false
            try {
                val conn = URL("http://connectivitycheck.gstatic.com/generate_204")
                    .openConnection(proxy) as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.instanceFollowRedirects = false
                val code = conn.responseCode
                conn.disconnect()
                LogStore.log("VPN", "Probe attempt ${attempt + 1}: HTTP $code")
                if (code in 200..399) {
                    LogStore.log("VPN", "Probe OK — the tunnel carries traffic")
                    return true
                }
            } catch (e: Exception) {
                LogStore.log("VPN", "Probe attempt ${attempt + 1} failed: ${e.message}")
            }
        }
        return false
    }
}
