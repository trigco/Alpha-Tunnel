package com.alphatunnel.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alphatunnel.app.data.AphFormat
import com.alphatunnel.app.data.LinkParser
import com.alphatunnel.app.data.Profile
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Trash2

@Composable
fun ProfilesScreen(
    profiles: List<Profile>,
    selectedId: String?,
    onSelect: (Profile) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Profile) -> Unit,
    onDelete: (Profile) -> Unit,
    onImport: (List<Profile>) -> Unit
) {
    var pendingDelete by remember { mutableStateOf<Profile?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var exportProfile by remember { mutableStateOf<Profile?>(null) }
    var aphExportProfile by remember { mutableStateOf<Profile?>(null) }
    val clipboard = LocalClipboardManager.current

    Box(Modifier.fillMaxSize()) {
        if (profiles.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("No profiles yet", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Tap + to add your first server profile.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(profiles, key = { it.id }) { profile ->
                    ProfileCard(
                        profile = profile,
                        selected = profile.id == selectedId,
                        onClick = { onSelect(profile) },
                        onEdit = { onEdit(profile) },
                        onDelete = { pendingDelete = profile },
                        onExport = { exportProfile = profile }
                    )
                }
            }
        }
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.End
        ) {
            SmallFloatingActionButton(onClick = { showImport = true }) {
                Icon(Lucide.Download, contentDescription = "Import profiles")
            }
            FloatingActionButton(onClick = onAdd) {
                Icon(Lucide.Plus, contentDescription = "Add profile")
            }
        }
    }

    if (showImport) {
        var importText by remember { mutableStateOf("") }
        var importMessage by remember { mutableStateOf<String?>(null) }
        var aphPassword by remember { mutableStateOf("") }
        val isAph = AphFormat.isAph(importText)
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Import profiles") },
            text = {
                Column {
                    Text(
                        "Paste one or more share links (vless, vmess, trojan, ss, socks, ssh), an Alpha Tunnel profile JSON, or a locked .aph share.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("vless://… or .aph content") }
                    )
                    if (isAph) {
                        OutlinedTextField(
                            value = aphPassword,
                            onValueChange = { aphPassword = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            label = { Text("Share password") },
                            singleLine = true
                        )
                        Text(
                            "This is a locked .aph share — it will import as connect-only.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    TextButton(onClick = {
                        clipboard.getText()?.text?.let { importText = it }
                    }) { Text("Paste from clipboard") }
                    importMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (isAph) {
                        try {
                            val profile = AphFormat.open(importText, aphPassword)
                            onImport(listOf(profile))
                            showImport = false
                        } catch (e: IllegalArgumentException) {
                            importMessage = e.message
                        }
                    } else {
                        val parsed = LinkParser.parse(importText)
                        if (parsed.isEmpty()) {
                            importMessage = "No valid links found."
                        } else {
                            onImport(parsed)
                            showImport = false
                        }
                    }
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) { Text("Cancel") }
            }
        )
    }

    exportProfile?.let { profile ->
        var copied by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { exportProfile = null },
            title = { Text("Export \"${profile.name}\"") },
            text = {
                Column {
                    Text(
                        "The full profile export carries everything, including the note. A standard link works in other Xray apps but has no note field. A locked .aph share is password-sealed — the receiver can only connect, never view or re-export it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = {
                        aphExportProfile = profile
                        exportProfile = null
                    }) { Text("Export locked .aph…") }
                    if (copied) {
                        Text("Copied to clipboard", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(LinkParser.toJson(profile)))
                    copied = true
                }) { Text("Copy full profile") }
            },
            dismissButton = {
                Row {
                    LinkParser.toUri(profile)?.let { uri ->
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(uri))
                            copied = true
                        }) { Text("Copy link") }
                    }
                    TextButton(onClick = { exportProfile = null }) { Text("Close") }
                }
            }
        )
    }

    aphExportProfile?.let { profile ->
        var password by remember { mutableStateOf("") }
        var daysText by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var done by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { aphExportProfile = null },
            title = { Text("Locked .aph share") },
            text = {
                Column {
                    Text(
                        "Sealed with your password (Argon2id + AES-256-GCM). Save the copied text as a .aph file and send it with the password — the receiver imports it as connect-only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        label = { Text("Share password (min 4 characters)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = daysText,
                        onValueChange = { daysText = it.filter { c -> c.isDigit() } },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        label = { Text("Expires in days (blank = never)") },
                        singleLine = true
                    )
                    error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                    }
                    if (done) {
                        Text(".aph copied to clipboard", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        val days = daysText.toLongOrNull()
                        val expiresAt = days?.let { System.currentTimeMillis() + it * 86_400_000L }
                        clipboard.setText(AnnotatedString(AphFormat.seal(profile, password, expiresAt)))
                        done = true
                        error = null
                    } catch (e: Exception) {
                        error = e.message
                    }
                }) { Text("Seal & copy") }
            },
            dismissButton = {
                TextButton(onClick = { aphExportProfile = null }) { Text("Close") }
            }
        )
    }

    pendingDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete profile?") },
            text = { Text("\"${profile.name}\" will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(profile)
                    pendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ProfileCard(
    profile: Profile,
    selected: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (profile.locked) {
                    Icon(Lucide.Lock, contentDescription = "Locked", modifier = Modifier.padding(end = 4.dp))
                }
                IconButton(onClick = onExport) { Icon(Lucide.Share2, contentDescription = "Export") }
                IconButton(onClick = onEdit) { Icon(Lucide.Pencil, contentDescription = "Edit") }
                IconButton(onClick = onDelete) { Icon(Lucide.Trash2, contentDescription = "Delete") }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(onClick = {}, label = { Text(profile.protocol.name) })
                val endpoint = when {
                    profile.domain.isNotBlank() -> profile.domain
                    else -> "${profile.address}:${profile.port}"
                }
                Text(endpoint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (profile.transportProtocol != null) {
                Text(
                    "via ${profile.transportProtocol}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (profile.note.isNotBlank()) {
                Text(profile.note, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
            if (selected) {
                Text(
                    "Selected",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}
