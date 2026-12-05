package com.alphatunnel.app.vpn

import alphatun.Alphatun
import com.alphatunnel.app.data.Profile
import libXray.LibXray
import org.json.JSONObject

/**
 * Starts and stops the real engines: the DNSTT pipe (alphatun) and the Xray
 * core (libXray), both inside the single combined Go runtime.
 *
 * Stage note: this runs in-process without a TUN interface yet, so the Xray
 * SOCKS proxy on 127.0.0.1:[XrayConfig.SOCKS_PORT] is live but system traffic
 * is not routed until the VpnService TUN stage lands. Socket protection is
 * therefore a no-op for now; it becomes real (VpnService.protect) with TUN.
 */
object EngineController {

    @Volatile
    private var initialized = false

    private fun ensureInit() {
        if (initialized) return
        initialized = true
        Alphatun.setLogger { msg -> LogStore.log("DNSTT", msg) }
        Alphatun.setProtector { true }
        LibXray.registerDialerController { true }
    }

    private fun invoke(method: String, payload: JSONObject? = null): JSONObject {
        val request = JSONObject()
            .put("apiVersion", 3)
            .put("method", method)
        if (payload != null) request.put("payload", payload)
        val raw = LibXray.invoke(request.toString())
        return JSONObject(raw ?: """{"success":false,"error":"empty response"}""")
    }

    fun start(profile: Profile) {
        ensureInit()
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
        val config = XrayConfig.build(profile)
        val response = invoke("runXray", JSONObject().put("xrayJson", config))
        if (!response.optBoolean("success")) {
            runCatching { Alphatun.stopDnstt() }
            throw IllegalStateException(response.optString("error").ifBlank { "Xray failed to start" })
        }
        LogStore.log("VPN", "Xray core started for ${profile.name} (${profile.protocol})")
    }

    fun stop() {
        runCatching { invoke("stopXray") }
        runCatching { Alphatun.stopDnstt() }
        LogStore.log("VPN", "Engines stopped")
    }
}
