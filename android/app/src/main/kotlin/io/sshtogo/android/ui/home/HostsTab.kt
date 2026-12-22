package io.sshtogo.android.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sshtogo.android.net.HostRequest
import io.sshtogo.android.net.HostState
import io.sshtogo.android.ui.theme.statusColors

@Composable
fun HostsTab(
    vm: HomeViewModel,
    state: HomeState,
    onNewSession: (host: String) -> Unit,
    onShowSessions: (host: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<HostState?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(emptySet<String>()) }

    if (adding || editing != null) {
        HostDialog(vm, editing, onDismiss = { adding = false; editing = null })
    }
    removing?.let { host ->
        ConfirmDialog(
            "Remove $host?", "Its sessions keep running, but ssh-to-go no longer shows them.", "Remove",
            onConfirm = {
                removing = null
                vm.removeHost(host) { _, error -> if (error != null) context.toast("Remove failed: $error") }
            },
            onDismiss = { removing = null },
        )
    }

    fun scan(host: String) {
        scanning = scanning + host
        vm.scanHost(host) { _, error ->
            scanning = scanning - host
            if (error != null) context.toast("$host: $error")
        }
    }

    Column(modifier.fillMaxSize()) {
        val online = state.hosts.count { it.online }
        val offline = state.hosts.size - online
        ScreenTitle("Hosts", subtitle = {
            Text(
                if (offline == 0) "$online online" else "$online online, $offline unreachable",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }) {
            IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, contentDescription = "Add host") }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.hosts, key = { it.name }) { h ->
                HostCard(
                    h,
                    sessions = state.live.count { it.hostName == h.name },
                    scanning = h.name in scanning,
                    onNewSession = { onNewSession(h.name) },
                    onShowSessions = { onShowSessions(h.name) },
                    onScan = { scan(h.name) },
                    onEdit = { editing = h },
                    onRemove = { removing = h.name },
                )
            }
        }
    }
}

@Composable
private fun HostCard(
    h: HostState,
    sessions: Int,
    scanning: Boolean,
    onNewSession: () -> Unit,
    onShowSessions: () -> Unit,
    onScan: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (h.online) statusColors.ok else MaterialTheme.colorScheme.error)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(h.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val facts = listOf(h.os, h.tmuxVersion).filter { it.isNotBlank() }
                    Text(
                        facts.joinToString(" · ").ifEmpty { "${h.user}@${h.address}" },
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${h.name}")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Check now") }, onClick = { menu = false; onScan() })
                        DropdownMenuItem(text = { Text("Edit host") }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(
                            text = { Text("Remove host", color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onRemove() },
                        )
                    }
                }
            }
            if (h.online) {
                h.metrics?.let { m ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Meter("CPU", m.cpu, Modifier.weight(1f))
                        Meter("Memory", m.mem, Modifier.weight(1f))
                        Meter("Disk", m.disk, Modifier.weight(1f))
                    }
                }
            } else {
                Text(
                    "Unreachable. ${h.error}".trim(), fontSize = 14.sp, color = MaterialTheme.colorScheme.error,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (h.online) {
                    CardButton("New session", Modifier.weight(1f), onClick = onNewSession)
                    CardButton(if (sessions == 1) "1 session" else "$sessions sessions", Modifier.weight(1f), onClick = onShowSessions)
                } else {
                    CardButton(if (scanning) "Trying…" else "Try again", Modifier.weight(1f), !scanning, onScan)
                    CardButton("Edit host", Modifier.weight(1f), onClick = onEdit)
                }
            }
        }
    }
}

@Composable
private fun CardButton(label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(12.dp), modifier = modifier.height(44.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) { Text(label, maxLines = 1) }
}

@Composable
private fun Meter(label: String, percent: Double, modifier: Modifier) {
    Column(modifier) {
        Row {
            Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("${percent.toInt()}%", fontSize = 13.sp)
        }
        LinearProgressIndicator(
            progress = { (percent / 100).toFloat().coerceIn(0f, 1f) },
            color = when {
                percent >= 85 -> MaterialTheme.colorScheme.error
                percent >= 60 -> statusColors.waiting
                else -> statusColors.ok
            },
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp),
        )
    }
}

/** Add a host, or edit [host]. Its key, OS and icon are kept; those are set on the web. */
@Composable
private fun HostDialog(vm: HomeViewModel, host: HostState?, onDismiss: () -> Unit) {
    val c = host?.config
    var name by remember { mutableStateOf(c?.name.orEmpty()) }
    var address by remember { mutableStateOf(c?.address.orEmpty()) }
    var user by remember { mutableStateOf(c?.user.orEmpty()) }
    var port by remember { mutableStateOf((c?.port?.takeIf { it > 0 } ?: 22).toString()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val portNumber = port.toIntOrNull()?.takeIf { it in 1..65535 }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (c == null) "Add host" else "Edit ${c.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(address, { address = it.trim() }, singleLine = true, label = { Text("Address") })
                if (c == null) {
                    OutlinedTextField(
                        name, { name = it }, singleLine = true, label = { Text("Name") },
                        placeholder = { Text("Same as the address") },
                    )
                }
                OutlinedTextField(
                    user, { user = it.trim() }, singleLine = true, label = { Text("User") },
                    placeholder = { Text(vm.state.value.settings.text("default_username")) },
                )
                OutlinedTextField(
                    port, { port = it }, singleLine = true, label = { Text("Port") }, isError = portNumber == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 14.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && address.isNotEmpty() && portNumber != null,
                onClick = {
                    busy = true
                    error = null
                    val req = HostRequest(
                        name = name.trim(), address = address, port = portNumber ?: 22, user = user,
                        keyName = c?.keyName.orEmpty(), os = c?.os.orEmpty(),
                        icon = c?.icon.orEmpty(), iconColor = c?.iconColor.orEmpty(),
                    )
                    vm.saveHost(c != null, req) { ok, err ->
                        busy = false
                        if (ok != null) onDismiss() else error = err
                    }
                },
            ) { Text(if (busy) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}
