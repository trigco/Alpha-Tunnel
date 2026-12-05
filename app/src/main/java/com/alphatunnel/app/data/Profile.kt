package com.alphatunnel.app.data

import kotlinx.serialization.Serializable

@Serializable
enum class Protocol {
    VLESS, VMESS, TROJAN, SHADOWSOCKS, SOCKS5, SSH, DNSTT, SLIPSTREAM, MASTERDNS, WIREGUARD
}

@Serializable
enum class Transport { TCP, WEBSOCKET, GRPC, HTTP_UPGRADE, XHTTP, KCP, QUIC }

@Serializable
enum class StreamSecurity { NONE, TLS, REALITY }

/** Full Xray-style stream settings — the §2b advanced matrix of the design doc. */
@Serializable
data class StreamSettings(
    val transport: Transport = Transport.TCP,
    val security: StreamSecurity = StreamSecurity.NONE,
    val sni: String = "",
    val hostHeader: String = "",
    val path: String = "",
    val alpn: String = "",
    val fingerprint: String = "chrome",
    val allowInsecure: Boolean = false,
    val realityPublicKey: String = "",
    val realityShortId: String = "",
    val realitySpiderX: String = "",
    val tcpHeaderType: String = "none",
    /** Extra headers as "Key: Value" lines (WebSocket / HTTP camouflage). */
    val customHeaders: String = "",
    // Finalmask (Xray stream-level mask, e.g. xdns over UDP — x-ui parity)
    val finalmaskUdpType: String = "",
    val finalmaskUdpDomain: String = "",
    val muxEnabled: Boolean = false,
    /** "" | packetaddr | xudp */
    val packetEncoding: String = "",
    // KCP tuning
    val kcpMtu: Int = 1350,
    val kcpTti: Int = 50,
    val kcpUplink: Int = 5,
    val kcpDownlink: Int = 20,
    val kcpCongestion: Boolean = false,
    val kcpHeaderType: String = "none",
    // QUIC tuning
    val quicSecurity: String = "none",
    val quicKey: String = "",
    val quicHeaderType: String = "none",
    // gRPC tuning
    val grpcAuthority: String = "",
    val grpcMultiMode: Boolean = false,
    // WebSocket early data
    val wsMaxEarlyData: Int = 0,
    val wsEarlyDataHeader: String = "",
    // XHTTP
    val xhttpMode: String = ""
)

/** SSH custom payload (HTTP Custom / DarkTunnel style). */
@Serializable
data class SshPayload(
    val payload: String = "",
    /** Payload send style: direct (send, no wait) | split (two parts) | inject (send + read the HTTP response first) */
    val mode: String = "direct",
    /** Transport: direct | proxy | stunnel (TLS wrap) | proxy_stunnel */
    val connectionType: String = "direct",
    val proxyHost: String = "",
    val proxyPort: Int = 8080
)

@Serializable
enum class ProfileOrigin { OWN, SHARED }

@Serializable
data class Profile(
    val id: String,
    val name: String,
    val protocol: Protocol,
    val address: String = "",
    val port: Int = 443,
    val uuid: String = "",
    /** VLESS encryption (Xray 26: "" = none, or an mlkem768x25519plus string). */
    val vlessEncryption: String = "",
    val password: String = "",
    val username: String = "",
    /** Shadowsocks cipher / VMess security etc. */
    val method: String = "",
    // DNS tunnels
    val domain: String = "",
    val publicKey: String = "",
    val resolver: String = "",
    /** Chaining: a transport tunnel (e.g. DNSTT) carrying this profile as payload. */
    val transportProtocol: Protocol? = null,
    val stream: StreamSettings = StreamSettings(),
    val sshPayload: SshPayload = SshPayload(),
    // Advanced
    val mtu: Int? = null,
    val udpgw: String = "",
    // Meta
    val note: String = "",
    val origin: ProfileOrigin = ProfileOrigin.OWN,
    val locked: Boolean = false,
    val expiresAt: Long? = null,
    val issuer: String = "",
    val shareMessage: String = ""
)
