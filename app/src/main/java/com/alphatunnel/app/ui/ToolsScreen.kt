package com.alphatunnel.app.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alphatunnel.app.data.AppSettings
import com.alphatunnel.app.vpn.LogStore
import com.alphatunnel.app.vpn.NetworkTools
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.Ruler
import com.composables.icons.lucide.ScrollText
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Trash2
import kotlinx.coroutines.launch

private enum class ToolPanel { SPEED, MTU, RESOLVERS, DNS }

@Composable
fun ToolsScreen(
    onOpenLogs: () -> Unit,
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onApplyMtu: (Int) -> Unit,
    onApplyResolver: (String) -> Unit
) {
    var open by remember { mutableStateOf<ToolPanel?>(null) }

    when (open) {
        ToolPanel.SPEED -> SpeedPanel { open = null }
        ToolPanel.MTU -> MtuPanel(onApplyMtu) { open = null }
        ToolPanel.RESOLVERS -> ResolverPanel(onApplyResolver) { open = null }
        ToolPanel.DNS -> DnsPanel(settings, onUpdateSettings) { open = null }
        null -> Column(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Tools", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            ToolRow(Lucide.ScrollText, "Logs", "Connection and engine logs", onClick = onOpenLogs)
            ToolRow(Lucide.Gauge, "Speed test", "Download / upload via Cloudflare", onClick = { open = ToolPanel.SPEED })
            ToolRow(Lucide.Ruler, "MTU finder", "Largest unfragmented packet on this network", onClick = { open = ToolPanel.MTU })
            ToolRow(Lucide.Search, "Resolver scanner", "Which DNS resolvers answer from here, and how fast", onClick = { open = ToolPanel.RESOLVERS })
            ToolRow(Lucide.Network, "DNS settings", "DNS servers for the VPN — forwarded through the tunnel", onClick = { open = ToolPanel.DNS })
        }
    }
}

@Composable
private fun ToolRow(icon: ImageVector, title: String, subtitle: String, onClick: (() -> Unit)?) {
    Card(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PanelHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
        IconButton(onClick = onBack) { Icon(Lucide.ChevronLeft, contentDescription = "Back") }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SpeedPanel(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<NetworkTools.SpeedResult?>(null) }
    var failed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        PanelHeader("Speed test", onBack)
        Text(
            "Measures the current network (through the tunnel when connected) using Cloudflare's speed endpoints.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                running = true
                failed = false
                scope.launch {
                    val r = NetworkTools.speedTest()
                    result = r
                    failed = r.downloadMbps == null && r.uploadMbps == null
                    running = false
                }
            },
            enabled = !running,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        ) { Text(if (running) "Testing…" else "Run speed test") }
        if (running) CircularProgressIndicator(Modifier.padding(top = 16.dp))
        result?.let { r ->
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Download: ${r.downloadMbps?.let { "%.1f Mbps".format(it) } ?: "failed"}", style = MaterialTheme.typography.titleMedium)
                Text("Upload: ${r.uploadMbps?.let { "%.1f Mbps".format(it) } ?: "failed"}", style = MaterialTheme.typography.titleMedium)
            }
        }
        if (failed) {
            Text("Could not reach the speed endpoints.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun MtuPanel(onApplyMtu: (Int) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var mtu by remember { mutableStateOf<Int?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        PanelHeader("MTU finder", onBack)
        Text(
            "Pings 8.8.8.8 with Don't-Fragment set and binary-searches the largest packet that passes. Useful on mobile data, where the path MTU is often below 1500.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                running = true
                unavailable = false
                scope.launch {
                    val found = NetworkTools.findMtu()
                    mtu = found
                    unavailable = found == null
                    running = false
                }
            },
            enabled = !running,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        ) { Text(if (running) "Probing…" else "Find MTU") }
        if (running) CircularProgressIndicator(Modifier.padding(top = 16.dp))
        mtu?.let { found ->
            Text("Path MTU: $found", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
            Text(
                "For DNS tunnels, the profile MTU usually works best a few hundred bytes below this (the tunnel adds its own overhead).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
            Button(onClick = { onApplyMtu(found) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text("Apply to selected profile")
            }
        }
        if (unavailable) {
            Text("Ping is not usable on this device/network, so the MTU could not be probed.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun ResolverPanel(onApplyResolver: (String) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<NetworkTools.ResolverResult>>(emptyList()) }
    var applied by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        PanelHeader("Resolver scanner", onBack)
        Text(
            "Sends a real DNS query to each resolver from this network. Tap a working resolver to use it in the selected profile (for DNSTT profiles).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                running = true
                scope.launch {
                    results = NetworkTools.scanResolvers()
                    running = false
                }
            },
            enabled = !running,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        ) { Text(if (running) "Scanning…" else "Scan resolvers") }
        if (running) CircularProgressIndicator(Modifier.padding(top = 16.dp))
        LazyColumn(Modifier.fillMaxSize().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results) { r ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = r.latencyMs != null) {
                        onApplyResolver(r.endpoint)
                        applied = r.endpoint
                    },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.label, style = MaterialTheme.typography.titleSmall)
                            Text(r.endpoint.removePrefix("https://"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            r.latencyMs?.let { "$it ms" } ?: "no response",
                            color = if (r.latencyMs != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        applied?.let {
            Text("Applied $it to the selected profile.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun DnsPanel(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit
) {
    var dns1 by remember { mutableStateOf(settings.dns1) }
    var dns2 by remember { mutableStateOf(settings.dns2) }
    var saved by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PanelHeader("DNS settings", onBack)
        Text(
            "These servers become the VPN's DNS. Every DNS query from your apps is forwarded through the tunnel to them — nothing leaks to the ISP resolver. Changes apply on the next connect.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LabeledField("Primary DNS", dns1, { dns1 = it; saved = false })
        LabeledField("Secondary DNS (optional)", dns2, { dns2 = it; saved = false })
        Button(
            onClick = {
                onUpdateSettings { it.copy(dns1 = dns1.trim().ifBlank { "1.1.1.1" }, dns2 = dns2.trim()) }
                saved = true
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Save DNS settings") }
        if (saved) Text("Saved.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun LogsScreen(onBack: () -> Unit) {
    val entries by LogStore.entries.collectAsState()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Logs", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, LogStore.exportText())
                }
                context.startActivity(Intent.createChooser(intent, "Share logs"))
            }) { Icon(Lucide.Share2, contentDescription = "Share logs") }
            IconButton(onClick = { LogStore.clear() }) { Icon(Lucide.Trash2, contentDescription = "Clear logs") }
            TextButtonBack(onBack)
        }
        if (entries.isEmpty()) {
            Text(
                "No log entries yet. Connect or add a profile and events will appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(entries) { entry ->
                    Text(
                        "${entry.time}  [${entry.tag}]  ${entry.message}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun TextButtonBack(onBack: () -> Unit) {
    TextButton(onClick = onBack) { Text("Back") }
}
