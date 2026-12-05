package com.alphatunnel.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alphatunnel.app.data.Profile
import com.alphatunnel.app.data.Protocol
import com.alphatunnel.app.data.StreamSecurity
import com.alphatunnel.app.data.Transport
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import java.util.UUID

private val tunnelProtocols = listOf(Protocol.DNSTT, Protocol.SLIPSTREAM, Protocol.MASTERDNS)

private val transportLabels = mapOf(
    Transport.TCP to "TCP",
    Transport.WEBSOCKET to "WebSocket",
    Transport.GRPC to "gRPC",
    Transport.HTTP_UPGRADE to "HTTPUpgrade",
    Transport.XHTTP to "XHTTP",
    Transport.KCP to "KCP",
    Transport.QUIC to "QUIC"
)

@Composable
fun ProfileEditorScreen(
    initial: Profile?,
    onSave: (Profile) -> Unit,
    onBack: () -> Unit
) {
    var p by remember {
        mutableStateOf(
            initial ?: Profile(id = UUID.randomUUID().toString(), name = "", protocol = Protocol.VLESS)
        )
    }
    var portText by remember { mutableStateOf(p.port.toString()) }
    var mtuText by remember { mutableStateOf(p.mtu?.toString() ?: "") }
    var advancedOpen by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf(false) }

    val isTunnel = p.protocol in tunnelProtocols
    val showTunnelFields = isTunnel || p.transportProtocol != null

    fun save() {
        if (p.name.isBlank()) {
            nameError = true
        } else {
            onSave(p.copy(port = portText.toIntOrNull() ?: 443, mtu = mtuText.toIntOrNull()))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Lucide.ChevronLeft, contentDescription = "Back") }
            Text(
                if (initial == null) "Add profile" else "Edit profile",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { save() }) { Text("Save") }
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Section {
                LabeledField("Name", p.name, { p = p.copy(name = it); nameError = false })
                if (nameError) {
                    Text("Name is required", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                ChipPicker(
                    "Protocol",
                    p.protocol.name,
                    Protocol.entries.map { it.name to it.name },
                    { p = p.copy(protocol = Protocol.valueOf(it)) }
                )
            }

            Section("Server") {
                LabeledField("Address", p.address, { p = p.copy(address = it) })
                LabeledField("Port", portText, { portText = it.filter { c -> c.isDigit() } })
            }

            Section("Credentials") {
                when (p.protocol) {
                    Protocol.VLESS -> {
                        LabeledField("UUID", p.uuid, { p = p.copy(uuid = it) })
                        ChipPicker(
                            "Flow",
                            p.method,
                            listOf("" to "none", "xtls-rprx-vision" to "xtls-rprx-vision"),
                            { p = p.copy(method = it) }
                        )
                        LabeledField("Encryption (blank = none, or mlkem… string)", p.vlessEncryption, { p = p.copy(vlessEncryption = it) })
                    }
                    Protocol.VMESS -> {
                        LabeledField("UUID", p.uuid, { p = p.copy(uuid = it) })
                        ChipPicker(
                            "Security",
                            p.method.ifBlank { "auto" },
                            listOf("auto", "aes-128-gcm", "chacha20-poly1305", "none").map { it to it },
                            { p = p.copy(method = it) }
                        )
                    }
                    Protocol.TROJAN -> LabeledField("Password", p.password, { p = p.copy(password = it) })
                    Protocol.SHADOWSOCKS -> {
                        LabeledField("Password", p.password, { p = p.copy(password = it) })
                        ChipPicker(
                            "Method",
                            p.method.ifBlank { "aes-256-gcm" },
                            listOf("aes-256-gcm", "aes-128-gcm", "chacha20-ietf-poly1305", "2022-blake3-aes-256-gcm").map { it to it },
                            { p = p.copy(method = it) }
                        )
                    }
                    Protocol.SOCKS5, Protocol.SSH -> {
                        LabeledField("Username", p.username, { p = p.copy(username = it) })
                        LabeledField("Password", p.password, { p = p.copy(password = it) })
                    }
                    else -> Text("No credentials for this protocol yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (!isTunnel) {
                Section("Carry over tunnel (optional)") {
                    ChipPicker(
                        "Tunnel",
                        p.transportProtocol?.name ?: "None",
                        listOf("None" to "None") + tunnelProtocols.map { it.name to it.name },
                        { p = p.copy(transportProtocol = if (it == "None") null else Protocol.valueOf(it)) }
                    )
                }
            }
            if (showTunnelFields) {
                Section("DNS tunnel") {
                    LabeledField("Domain", p.domain, { p = p.copy(domain = it) })
                    LabeledField("Public key", p.publicKey, { p = p.copy(publicKey = it) })
                    LabeledField("Resolver (UDP host:port or DoH URL)", p.resolver, { p = p.copy(resolver = it) })
                }
            }

            if (p.protocol == Protocol.SSH) {
                Section("SSH connection") {
                    ChipPicker(
                        "Connection type",
                        p.sshPayload.connectionType,
                        listOf(
                            "direct" to "Direct",
                            "proxy" to "Proxy",
                            "stunnel" to "Stunnel (TLS)",
                            "proxy_stunnel" to "Proxy + Stunnel"
                        ),
                        { p = p.copy(sshPayload = p.sshPayload.copy(connectionType = it)) }
                    )
                    if (p.sshPayload.connectionType == "proxy" || p.sshPayload.connectionType == "proxy_stunnel") {
                        LabeledField("Proxy host", p.sshPayload.proxyHost, { p = p.copy(sshPayload = p.sshPayload.copy(proxyHost = it)) })
                        LabeledField(
                            "Proxy port",
                            if (p.sshPayload.proxyPort == 0) "" else p.sshPayload.proxyPort.toString(),
                            { v -> p = p.copy(sshPayload = p.sshPayload.copy(proxyPort = v.filter { c -> c.isDigit() }.toIntOrNull() ?: 0)) }
                        )
                    }
                    if (p.sshPayload.connectionType == "stunnel" || p.sshPayload.connectionType == "proxy_stunnel") {
                        LabeledField("SNI (TLS server name)", p.stream.sni, { p = p.copy(stream = p.stream.copy(sni = it)) })
                    }
                    LabeledField("Payload", p.sshPayload.payload, { p = p.copy(sshPayload = p.sshPayload.copy(payload = it)) }, singleLine = false, minLines = 3)
                    ChipPicker(
                        "Payload mode",
                        p.sshPayload.mode,
                        listOf("direct" to "Direct", "split" to "Split", "inject" to "Inject"),
                        { p = p.copy(sshPayload = p.sshPayload.copy(mode = it)) }
                    )
                }
            }

            if (p.protocol != Protocol.SSH && p.protocol !in tunnelProtocols) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { advancedOpen = !advancedOpen }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Stream settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Icon(if (advancedOpen) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null)
                    }
                    if (advancedOpen) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                            ChipPicker(
                                "Transport",
                                p.stream.transport.name,
                                Transport.entries.map { it.name to (transportLabels[it] ?: it.name) },
                                { p = p.copy(stream = p.stream.copy(transport = Transport.valueOf(it))) }
                            )
                            when (p.stream.transport) {
                                Transport.TCP -> {
                                    ChipPicker(
                                        "TCP header type",
                                        p.stream.tcpHeaderType,
                                        listOf("none" to "none", "http" to "http"),
                                        { p = p.copy(stream = p.stream.copy(tcpHeaderType = it)) }
                                    )
                                    if (p.stream.tcpHeaderType == "http") {
                                        LabeledField("Host header", p.stream.hostHeader, { p = p.copy(stream = p.stream.copy(hostHeader = it)) })
                                        LabeledField("Custom headers (Key: Value per line)", p.stream.customHeaders, { p = p.copy(stream = p.stream.copy(customHeaders = it)) }, singleLine = false, minLines = 2)
                                    }
                                }
                                Transport.WEBSOCKET -> {
                                    LabeledField("Host header", p.stream.hostHeader, { p = p.copy(stream = p.stream.copy(hostHeader = it)) })
                                    LabeledField("Path", p.stream.path, { p = p.copy(stream = p.stream.copy(path = it)) })
                                    LabeledField("Custom headers (Key: Value per line)", p.stream.customHeaders, { p = p.copy(stream = p.stream.copy(customHeaders = it)) }, singleLine = false, minLines = 2)
                                    LabeledField("Max early data (0 = off)", if (p.stream.wsMaxEarlyData == 0) "" else p.stream.wsMaxEarlyData.toString(), { v ->
                                        p = p.copy(stream = p.stream.copy(wsMaxEarlyData = v.filter { c -> c.isDigit() }.toIntOrNull() ?: 0))
                                    })
                                    if (p.stream.wsMaxEarlyData > 0) {
                                        LabeledField("Early data header name", p.stream.wsEarlyDataHeader, { p = p.copy(stream = p.stream.copy(wsEarlyDataHeader = it)) })
                                    }
                                }
                                Transport.GRPC -> {
                                    LabeledField("Service name", p.stream.path, { p = p.copy(stream = p.stream.copy(path = it)) })
                                    LabeledField("Authority", p.stream.grpcAuthority, { p = p.copy(stream = p.stream.copy(grpcAuthority = it)) })
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Text("Multi mode", modifier = Modifier.weight(1f))
                                        Switch(checked = p.stream.grpcMultiMode, onCheckedChange = { p = p.copy(stream = p.stream.copy(grpcMultiMode = it)) })
                                    }
                                }
                                Transport.HTTP_UPGRADE -> {
                                    LabeledField("Host", p.stream.hostHeader, { p = p.copy(stream = p.stream.copy(hostHeader = it)) })
                                    LabeledField("Path", p.stream.path, { p = p.copy(stream = p.stream.copy(path = it)) })
                                }
                                Transport.XHTTP -> {
                                    LabeledField("Host", p.stream.hostHeader, { p = p.copy(stream = p.stream.copy(hostHeader = it)) })
                                    LabeledField("Path", p.stream.path, { p = p.copy(stream = p.stream.copy(path = it)) })
                                    ChipPicker(
                                        "Mode",
                                        p.stream.xhttpMode,
                                        listOf("" to "default", "auto" to "auto", "packet-up" to "packet-up", "stream-up" to "stream-up"),
                                        { p = p.copy(stream = p.stream.copy(xhttpMode = it)) }
                                    )
                                }
                                Transport.KCP -> {
                                    LabeledField("KCP MTU", p.stream.kcpMtu.toString(), { v ->
                                        p = p.copy(stream = p.stream.copy(kcpMtu = v.filter { c -> c.isDigit() }.toIntOrNull() ?: 1350))
                                    })
                                    LabeledField("KCP TTI (ms)", p.stream.kcpTti.toString(), { v ->
                                        p = p.copy(stream = p.stream.copy(kcpTti = v.filter { c -> c.isDigit() }.toIntOrNull() ?: 50))
                                    })
                                    LabeledField("Uplink capacity (MB/s)", p.stream.kcpUplink.toString(), { v ->
                                        p = p.copy(stream = p.stream.copy(kcpUplink = v.filter { c -> c.isDigit() }.toIntOrNull() ?: 5))
                                    })
                                    LabeledField("Downlink capacity (MB/s)", p.stream.kcpDownlink.toString(), { v ->
                                        p = p.copy(stream = p.stream.copy(kcpDownlink = v.filter { c -> c.isDigit() }.toIntOrNull() ?: 20))
                                    })
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Text("Congestion", modifier = Modifier.weight(1f))
                                        Switch(checked = p.stream.kcpCongestion, onCheckedChange = { p = p.copy(stream = p.stream.copy(kcpCongestion = it)) })
                                    }
                                    ChipPicker(
                                        "KCP header type",
                                        p.stream.kcpHeaderType,
                                        listOf("none", "srtp", "utp", "wechat-video", "dtls", "wireguard").map { it to it },
                                        { p = p.copy(stream = p.stream.copy(kcpHeaderType = it)) }
                                    )
                                }
                                Transport.QUIC -> {
                                    ChipPicker(
                                        "QUIC security",
                                        p.stream.quicSecurity,
                                        listOf("none", "aes-128-gcm", "chacha20-poly1305").map { it to it },
                                        { p = p.copy(stream = p.stream.copy(quicSecurity = it)) }
                                    )
                                    LabeledField("QUIC key", p.stream.quicKey, { p = p.copy(stream = p.stream.copy(quicKey = it)) })
                                    ChipPicker(
                                        "QUIC header type",
                                        p.stream.quicHeaderType,
                                        listOf("none", "srtp", "utp", "wechat-video", "dtls", "wireguard").map { it to it },
                                        { p = p.copy(stream = p.stream.copy(quicHeaderType = it)) }
                                    )
                                }
                            }
                            ChipPicker(
                                "Security",
                                p.stream.security.name,
                                StreamSecurity.entries.map { it.name to it.name },
                                { p = p.copy(stream = p.stream.copy(security = StreamSecurity.valueOf(it))) }
                            )
                            when (p.stream.security) {
                                StreamSecurity.TLS -> {
                                    LabeledField("SNI", p.stream.sni, { p = p.copy(stream = p.stream.copy(sni = it)) })
                                    LabeledField("ALPN (comma separated)", p.stream.alpn, { p = p.copy(stream = p.stream.copy(alpn = it)) })
                                    ChipPicker(
                                        "Fingerprint",
                                        p.stream.fingerprint,
                                        listOf("chrome", "firefox", "safari", "edge", "random").map { it to it },
                                        { p = p.copy(stream = p.stream.copy(fingerprint = it)) }
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Text("Allow insecure TLS", modifier = Modifier.weight(1f))
                                        Switch(checked = p.stream.allowInsecure, onCheckedChange = { p = p.copy(stream = p.stream.copy(allowInsecure = it)) })
                                    }
                                }
                                StreamSecurity.REALITY -> {
                                    LabeledField("SNI", p.stream.sni, { p = p.copy(stream = p.stream.copy(sni = it)) })
                                    ChipPicker(
                                        "Fingerprint",
                                        p.stream.fingerprint,
                                        listOf("chrome", "firefox", "safari", "edge", "random").map { it to it },
                                        { p = p.copy(stream = p.stream.copy(fingerprint = it)) }
                                    )
                                    LabeledField("REALITY public key", p.stream.realityPublicKey, { p = p.copy(stream = p.stream.copy(realityPublicKey = it)) })
                                    LabeledField("REALITY short ID", p.stream.realityShortId, { p = p.copy(stream = p.stream.copy(realityShortId = it)) })
                                    LabeledField("REALITY spiderX", p.stream.realitySpiderX, { p = p.copy(stream = p.stream.copy(realitySpiderX = it)) })
                                }
                                StreamSecurity.NONE -> Unit
                            }
                            ChipPicker(
                                "Finalmask (UDP)",
                                p.stream.finalmaskUdpType,
                                listOf("" to "none", "xdns" to "xdns"),
                                { p = p.copy(stream = p.stream.copy(finalmaskUdpType = it)) }
                            )
                            if (p.stream.finalmaskUdpType == "xdns") {
                                LabeledField("Finalmask domain", p.stream.finalmaskUdpDomain, { p = p.copy(stream = p.stream.copy(finalmaskUdpDomain = it)) })
                            }
                            ChipPicker(
                                "Packet encoding",
                                p.stream.packetEncoding,
                                listOf("" to "none", "packetaddr" to "packetaddr", "xudp" to "xudp"),
                                { p = p.copy(stream = p.stream.copy(packetEncoding = it)) }
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Mux (multiplex)", modifier = Modifier.weight(1f))
                                Switch(checked = p.stream.muxEnabled, onCheckedChange = { p = p.copy(stream = p.stream.copy(muxEnabled = it)) })
                            }
                        }
                    }
                }
            }

            Section("Connection") {
                LabeledField("MTU override (blank = default)", mtuText, { mtuText = it.filter { c -> c.isDigit() } })
                LabeledField("UDPGW address (host:port)", p.udpgw, { p = p.copy(udpgw = it) })
            }


            Section("Note") {
                LabeledField("Profile note", p.note, { p = p.copy(note = it) }, singleLine = false, minLines = 2)
            }

            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text("Save profile")
            }
        }
    }
}

/** Flat section: a small header over plain fields — no cards, no sheets. */
@Composable
private fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title != null) {
            Text(
                title.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        content()
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}
