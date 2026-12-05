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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Sheet {
                LabeledField("Name", p.name, { p = p.copy(name = it); nameError = false })
                if (nameError) {
                    Text("Name is required", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                PickerField(
                    "Protocol",
                    p.protocol.name,
                    Protocol.entries.map { it.name },
                    { p = p.copy(protocol = Protocol.valueOf(it)) }
                )
            }

            Sheet(title = "Server") {
                LabeledField("Address", p.address, { p = p.copy(address = it) })
                LabeledField("Port", portText, { portText = it.filter { c -> c.isDigit() } })
            }

            Sheet(title = "Credentials") {
                when (p.protocol) {
                    Protocol.VLESS, Protocol.VMESS -> {
                        LabeledField("UUID", p.uuid, { p = p.copy(uuid = it) })
                        if (p.protocol == Protocol.VMESS) {
                            PickerField("Security", p.method.ifBlank { "auto" }, listOf("auto", "aes-128-gcm", "chacha20-poly1305", "none"), { p = p.copy(method = it) })
                        }
                    }
                    Protocol.TROJAN -> LabeledField("Password", p.password, { p = p.copy(password = it) })
                    Protocol.SHADOWSOCKS -> {
                        LabeledField("Password", p.password, { p = p.copy(password = it) })
                        PickerField("Method", p.method.ifBlank { "aes-256-gcm" }, listOf("aes-256-gcm", "aes-128-gcm", "chacha20-ietf-poly1305", "2022-blake3-aes-256-gcm"), { p = p.copy(method = it) })
                    }
                    Protocol.SOCKS5, Protocol.SSH -> {
                        LabeledField("Username", p.username, { p = p.copy(username = it) })
                        LabeledField("Password", p.password, { p = p.copy(password = it) })
                    }
                    else -> Text("No credentials for this protocol yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (!isTunnel) {
                Sheet(title = "Carry over tunnel (optional)") {
                    PickerField(
                        "Tunnel",
                        p.transportProtocol?.name ?: "None",
                        listOf("None") + tunnelProtocols.map { it.name },
                        { p = p.copy(transportProtocol = if (it == "None") null else Protocol.valueOf(it)) }
                    )
                }
            }
            if (showTunnelFields) {
                Sheet(title = "DNS tunnel") {
                    LabeledField("Domain", p.domain, { p = p.copy(domain = it) })
                    LabeledField("Public key", p.publicKey, { p = p.copy(publicKey = it) })
                    LabeledField("Resolver (UDP host:port or DoH URL)", p.resolver, { p = p.copy(resolver = it) })
                }
            }

            if (p.protocol == Protocol.SSH) {
                Sheet(title = "SSH payload") {
                    LabeledField("Payload", p.sshPayload.payload, { p = p.copy(sshPayload = p.sshPayload.copy(payload = it)) }, singleLine = false, minLines = 3)
                    PickerField("Payload mode", p.sshPayload.mode, listOf("direct", "split", "inject"), { p = p.copy(sshPayload = p.sshPayload.copy(mode = it)) })
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { advancedOpen = !advancedOpen }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Advanced", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Icon(if (advancedOpen) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null)
                }
                if (advancedOpen) {
                    Column(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PickerField("Transport", p.stream.transport.name, Transport.entries.map { it.name }, { p = p.copy(stream = p.stream.copy(transport = Transport.valueOf(it))) })
                        PickerField("Security", p.stream.security.name, StreamSecurity.entries.map { it.name }, { p = p.copy(stream = p.stream.copy(security = StreamSecurity.valueOf(it))) })
                        LabeledField("SNI", p.stream.sni, { p = p.copy(stream = p.stream.copy(sni = it)) })
                        LabeledField("Host header", p.stream.hostHeader, { p = p.copy(stream = p.stream.copy(hostHeader = it)) })
                        LabeledField("Path", p.stream.path, { p = p.copy(stream = p.stream.copy(path = it)) })
                        LabeledField("ALPN", p.stream.alpn, { p = p.copy(stream = p.stream.copy(alpn = it)) })
                        PickerField("Fingerprint", p.stream.fingerprint, listOf("chrome", "firefox", "safari", "edge", "random"), { p = p.copy(stream = p.stream.copy(fingerprint = it)) })
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Allow insecure TLS", modifier = Modifier.weight(1f))
                            Switch(checked = p.stream.allowInsecure, onCheckedChange = { p = p.copy(stream = p.stream.copy(allowInsecure = it)) })
                        }
                        if (p.stream.security == StreamSecurity.REALITY) {
                            LabeledField("REALITY public key", p.stream.realityPublicKey, { p = p.copy(stream = p.stream.copy(realityPublicKey = it)) })
                            LabeledField("REALITY short ID", p.stream.realityShortId, { p = p.copy(stream = p.stream.copy(realityShortId = it)) })
                            LabeledField("REALITY spiderX", p.stream.realitySpiderX, { p = p.copy(stream = p.stream.copy(realitySpiderX = it)) })
                        }
                        PickerField("TCP header type", p.stream.tcpHeaderType, listOf("none", "http"), { p = p.copy(stream = p.stream.copy(tcpHeaderType = it)) })
                        LabeledField("Custom headers (Key: Value per line)", p.stream.customHeaders, { p = p.copy(stream = p.stream.copy(customHeaders = it)) }, singleLine = false, minLines = 2)
                        LabeledField("MTU override (blank = default)", mtuText, { mtuText = it.filter { c -> c.isDigit() } })
                        LabeledField("UDPGW address (host:port)", p.udpgw, { p = p.copy(udpgw = it) })
                    }
                }
            }

            Sheet(title = "Note") {
                LabeledField("Profile note", p.note, { p = p.copy(note = it) }, singleLine = false, minLines = 2)
            }

            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
                Text("Save profile")
            }
        }
    }
}

@Composable
private fun Sheet(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
}
