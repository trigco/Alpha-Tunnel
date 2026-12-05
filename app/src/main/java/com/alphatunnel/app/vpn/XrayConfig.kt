package com.alphatunnel.app.vpn

import com.alphatunnel.app.data.Profile
import com.alphatunnel.app.data.Protocol
import com.alphatunnel.app.data.StreamSecurity
import com.alphatunnel.app.data.Transport
import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the Xray-core JSON config for a profile.
 *
 * Chaining model: when a profile is carried over a DNS tunnel, the DNSTT
 * pipe listens on 127.0.0.1:[DNSTT_PORT] and the outbound dials the pipe
 * instead of the real server (the dnstt-server's fixed upstream is the real
 * server). When the profile's own protocol is a DNS tunnel, the payload is
 * SOCKS5 terminated at the server end, so the outbound is a SOCKS proxy
 * pointing at the pipe.
 */
object XrayConfig {
    const val SOCKS_PORT = 10808
    const val DNSTT_PORT = 17997

    private val tunnelProtocols = listOf(Protocol.DNSTT, Protocol.SLIPSTREAM, Protocol.MASTERDNS)

    fun needsTunnel(profile: Profile): Boolean =
        profile.transportProtocol != null || profile.protocol in tunnelProtocols

    fun build(profile: Profile, addressOverride: String? = null): String {
        val chained = profile.transportProtocol != null
        val tunnelPayload = profile.protocol in tunnelProtocols

        val root = JSONObject()
        root.put("log", JSONObject().put("loglevel", "warning"))
        root.put("dns", JSONObject().put("servers", JSONArray().put("1.1.1.1")))

        val socksIn = JSONObject()
            .put("tag", "socks-in")
            .put("listen", "127.0.0.1")
            .put("port", SOCKS_PORT)
            .put("protocol", "socks")
            .put("settings", JSONObject().put("udp", true))
            .put(
                "sniffing",
                JSONObject().put("enabled", true)
                    .put("destOverride", JSONArray().put("http").put("tls"))
            )
        root.put("inbounds", JSONArray().put(socksIn))

        val out = JSONObject().put("tag", "proxy")
        if (tunnelPayload) {
            out.put("protocol", "socks")
            out.put(
                "settings",
                JSONObject().put(
                    "servers",
                    JSONArray().put(JSONObject().put("address", "127.0.0.1").put("port", DNSTT_PORT))
                )
            )
        } else {
            // Direct profiles dial the address the VpnService resolved
            // through the system (carrier) resolver BEFORE the TUN came
            // up: Xray's own DNS (UDP 1.1.1.1:53) is intercepted on the
            // user's ISP and the dial hangs with no error. The TLS
            // serverName/SNI and cert names still use the domain.
            val address = when {
                chained -> "127.0.0.1"
                !addressOverride.isNullOrBlank() -> addressOverride
                else -> profile.address
            }
            val port = if (chained) DNSTT_PORT else profile.port
            when (profile.protocol) {
                Protocol.VLESS -> {
                    out.put("protocol", "vless")
                    out.put(
                        "settings",
                        JSONObject().put(
                            "vnext",
                            JSONArray().put(
                                JSONObject().put("address", address).put("port", port)
                                    .put(
                                        "users",
                                        JSONArray().put(
                                            JSONObject().put("id", profile.uuid)
                                                .put("encryption", profile.vlessEncryption.ifBlank { "none" })
                                                .apply {
                                                    if (profile.method.isNotBlank()) put("flow", profile.method)
                                                }
                                        )
                                    )
                            )
                        )
                    )
                }
                Protocol.VMESS -> {
                    out.put("protocol", "vmess")
                    out.put(
                        "settings",
                        JSONObject().put(
                            "vnext",
                            JSONArray().put(
                                JSONObject().put("address", address).put("port", port)
                                    .put(
                                        "users",
                                        JSONArray().put(
                                            JSONObject().put("id", profile.uuid).put("alterId", 0)
                                                .put("security", profile.method.ifBlank { "auto" })
                                        )
                                    )
                            )
                        )
                    )
                }
                Protocol.TROJAN -> {
                    out.put("protocol", "trojan")
                    out.put(
                        "settings",
                        JSONObject().put(
                            "servers",
                            JSONArray().put(
                                JSONObject().put("address", address).put("port", port)
                                    .put("password", profile.password)
                            )
                        )
                    )
                }
                Protocol.SHADOWSOCKS -> {
                    out.put("protocol", "shadowsocks")
                    out.put(
                        "settings",
                        JSONObject().put(
                            "servers",
                            JSONArray().put(
                                JSONObject().put("address", address).put("port", port)
                                    .put("password", profile.password)
                                    .put("method", profile.method.ifBlank { "aes-256-gcm" })
                            )
                        )
                    )
                }
                Protocol.SOCKS5 -> {
                    out.put("protocol", "socks")
                    val server = JSONObject().put("address", address).put("port", port)
                    if (profile.username.isNotBlank()) {
                        server.put(
                            "users",
                            JSONArray().put(
                                JSONObject().put("user", profile.username).put("pass", profile.password)
                            )
                        )
                    }
                    out.put("settings", JSONObject().put("servers", JSONArray().put(server)))
                }
                else -> throw IllegalArgumentException("Protocol ${profile.protocol} is not supported by the engine yet")
            }
            if (profile.stream.packetEncoding.isNotBlank()) {
                out.optJSONObject("settings")?.put("packetEncoding", profile.stream.packetEncoding)
            }
            out.put("streamSettings", streamSettings(profile))
            if (profile.stream.muxEnabled) {
                out.put("mux", JSONObject().put("enabled", true).put("concurrency", 8))
            }
        }

        root.put(
            "outbounds",
            JSONArray().put(out).put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
        )
        root.put(
            "routing",
            JSONObject().put(
                "rules",
                JSONArray().put(
                    JSONObject().put("type", "field")
                        .put("inboundTag", JSONArray().put("socks-in"))
                        .put("outboundTag", "proxy")
                )
            )
        )
        return root.toString()
    }

    private fun streamSettings(profile: Profile): JSONObject {
        val s = profile.stream
        val ss = JSONObject()
        ss.put(
            "network",
            when (s.transport) {
                Transport.TCP -> "tcp"
                Transport.WEBSOCKET -> "ws"
                Transport.GRPC -> "grpc"
                Transport.HTTP_UPGRADE -> "httpupgrade"
                Transport.XHTTP -> "xhttp"
                Transport.KCP -> "kcp"
                Transport.QUIC -> "quic"
            }
        )
        ss.put(
            "security",
            when (s.security) {
                StreamSecurity.NONE -> "none"
                StreamSecurity.TLS -> "tls"
                StreamSecurity.REALITY -> "reality"
            }
        )
        when (s.security) {
            StreamSecurity.TLS -> {
                val tls = JSONObject()
                if (s.sni.isNotBlank()) tls.put("serverName", s.sni)
                if (s.alpn.isNotBlank()) {
                    tls.put("alpn", JSONArray(s.alpn.split(",").map { it.trim() }))
                }
                if (s.fingerprint.isNotBlank()) tls.put("fingerprint", s.fingerprint)
                // Xray 26 removed "allowInsecure". Verified against the
                // xray-core source AND a live server: with neither pcs nor
                // vcn set, Go's default verification runs against the SNI —
                // which FAILS for fronted configs (SNI whatsapp.net, cert
                // issued for the server's own domain). Setting vcn switches
                // Xray to its own verifier, which accepts the cert if it is
                // valid for ANY listed name — so for allowInsecure we list
                // the server address and the SNI. In strict mode we omit
                // vcn and default verification applies.
                if (s.allowInsecure) {
                    val names = listOf(profile.address, s.sni)
                        .filter { it.isNotBlank() }
                        .distinct()
                    if (names.isNotEmpty()) {
                        tls.put("verifyPeerCertByName", names.joinToString(","))
                    }
                }
                ss.put("tlsSettings", tls)
            }
            StreamSecurity.REALITY -> {
                val reality = JSONObject()
                if (s.sni.isNotBlank()) reality.put("serverName", s.sni)
                reality.put("publicKey", s.realityPublicKey)
                reality.put("shortId", s.realityShortId)
                if (s.realitySpiderX.isNotBlank()) reality.put("spiderX", s.realitySpiderX)
                if (s.fingerprint.isNotBlank()) reality.put("fingerprint", s.fingerprint)
                ss.put("realitySettings", reality)
            }
            StreamSecurity.NONE -> Unit
        }
        when (s.transport) {
            Transport.WEBSOCKET -> {
                val ws = JSONObject()
                if (s.path.isNotBlank()) ws.put("path", s.path)
                val headers = JSONObject()
                if (s.hostHeader.isNotBlank()) headers.put("Host", s.hostHeader)
                putCustomHeaders(headers, s.customHeaders)
                if (headers.length() > 0) ws.put("headers", headers)
                if (s.wsMaxEarlyData > 0) {
                    ws.put("maxEarlyData", s.wsMaxEarlyData)
                    if (s.wsEarlyDataHeader.isNotBlank()) ws.put("earlyDataHeaderName", s.wsEarlyDataHeader)
                }
                ss.put("wsSettings", ws)
            }
            Transport.GRPC -> {
                val grpc = JSONObject()
                if (s.path.isNotBlank()) grpc.put("serviceName", s.path)
                if (s.grpcAuthority.isNotBlank()) grpc.put("authority", s.grpcAuthority)
                if (s.grpcMultiMode) grpc.put("multiMode", true)
                ss.put("grpcSettings", grpc)
            }
            Transport.XHTTP -> {
                val xhttp = JSONObject()
                if (s.path.isNotBlank()) xhttp.put("path", s.path)
                if (s.hostHeader.isNotBlank()) xhttp.put("host", s.hostHeader)
                if (s.xhttpMode.isNotBlank()) xhttp.put("mode", s.xhttpMode)
                ss.put("xhttpSettings", xhttp)
            }
            Transport.HTTP_UPGRADE -> {
                val hu = JSONObject()
                if (s.path.isNotBlank()) hu.put("path", s.path)
                if (s.hostHeader.isNotBlank()) hu.put("host", s.hostHeader)
                ss.put("httpupgradeSettings", hu)
            }
            Transport.TCP -> {
                if (s.tcpHeaderType == "http") {
                    val request = JSONObject()
                    val headers = JSONObject()
                    if (s.hostHeader.isNotBlank()) {
                        headers.put("Host", JSONArray().put(s.hostHeader))
                    }
                    if (headers.length() > 0) request.put("headers", headers)
                    ss.put(
                        "tcpSettings",
                        JSONObject().put(
                            "header",
                            JSONObject().put("type", "http").put("request", request)
                        )
                    )
                }
            }
            Transport.KCP -> {
                ss.put(
                    "kcpSettings",
                    JSONObject().put("mtu", s.kcpMtu)
                        .put("tti", s.kcpTti)
                        .put("uplinkCapacity", s.kcpUplink)
                        .put("downlinkCapacity", s.kcpDownlink)
                        .put("congestion", s.kcpCongestion)
                        .put("header", JSONObject().put("type", s.kcpHeaderType))
                )
            }
            Transport.QUIC -> {
                val quic = JSONObject()
                    .put("security", s.quicSecurity.ifBlank { "none" })
                    .put("header", JSONObject().put("type", s.quicHeaderType.ifBlank { "none" }))
                if (s.quicKey.isNotBlank()) quic.put("key", s.quicKey)
                ss.put("quicSettings", quic)
            }
            else -> Unit
        }
        if (s.finalmaskUdpType.isNotBlank()) {
            val mask = JSONObject().put("type", s.finalmaskUdpType)
            if (s.finalmaskUdpDomain.isNotBlank()) {
                mask.put("settings", JSONObject().put("domain", s.finalmaskUdpDomain))
            }
            ss.put("finalmask", JSONObject().put("udp", JSONArray().put(mask)))
        }
        return ss
    }

    private fun putCustomHeaders(target: JSONObject, raw: String) {
        raw.lines().forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                target.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim())
            }
        }
    }
}
