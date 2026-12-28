package io.sshtogo.android.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.appVersionName
import io.sshtogo.android.data.AppPreferences
import io.sshtogo.android.data.ServerProfile
import io.sshtogo.android.data.SessionGrouping
import io.sshtogo.android.data.SessionSort
import io.sshtogo.android.data.ThemeMode
import io.sshtogo.android.terminal.TerminalPalette
import io.sshtogo.android.ui.theme.statusColors

/** A one-of-many setting being changed: its options as value to label. */
private class Choice(val title: String, val options: List<Pair<String, String>>, val current: String, val onPick: (String) -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTab(vm: HomeViewModel, state: HomeState, onAddServer: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = SshToGoApplication.instance
    val prefs = app.prefs
    val profiles by app.profileStore.profiles.collectAsState()
    var choice by remember { mutableStateOf<Choice?>(null) }
    var removing by remember { mutableStateOf<ServerProfile?>(null) }

    choice?.let { c ->
        ModalBottomSheet(onDismissRequest = { choice = null }) {
            Text(
                c.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                c.options.forEach { (value, label) ->
                    ActionRow(label, onClick = { choice = null; c.onPick(value) }) {
                        if (value == c.current) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = statusColors.link)
                    }
                }
            }
        }
    }
    removing?.let { p ->
        ConfirmDialog(
            "Remove ${p.name}?",
            "The app forgets its address and token. Nothing changes on the server. To add it back you need an API token.",
            "Remove",
            onConfirm = { removing = null; app.terminals.closeAll(p.id); app.profileStore.remove(p.id) },
            onDismiss = { removing = null },
        )
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        ScreenTitle("Settings")

        Section("Servers") {
            profiles.forEach { p ->
                val current = p.id == vm.profile.id
                ActionRow(
                    p.name, onClick = { app.profileStore.setActive(p.id) },
                    detail = p.baseUrl.substringAfter("://"),
                ) {
                    if (current) {
                        Text(
                            if (state.error != null) "Can't connect" else "Connected", fontSize = 14.sp,
                            color = if (state.error != null) MaterialTheme.colorScheme.error else statusColors.link,
                        )
                    }
                    IconButton(onClick = { removing = p }) {
                        Icon(
                            Icons.Outlined.DeleteOutline, contentDescription = "Remove ${p.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Divider()
            }
            ActionRow("Add server", onAddServer) { Icon(Icons.Filled.Add, contentDescription = null, tint = statusColors.link) }
        }

        Section("New sessions") {
            val hosts = state.hosts.map { it.name }
            val default = state.defaultHost
            val recent = "Most recently used"
            ActionRow(
                "Default host", detail = "Shared with the web",
                value = when (default) { "" -> recent; in hosts -> default; else -> "$default (removed)" },
                onClick = {
                    choice = Choice("Default host", listOf("" to recent) + hosts.map { it to it }, default) { picked ->
                        vm.setDefaultHost(picked) { _, error -> if (error != null) context.toast("Couldn't save: $error") }
                    }
                },
            )
        }

        Section("Terminal") {
            ActionRow(
                "Theme", detail = "For sessions without their own",
                value = TerminalPalette.fromName(prefs.defaultPalette).displayName,
                onClick = {
                    choice = Choice(
                        "Terminal theme", TerminalPalette.entries.map { it.name to it.displayName }, prefs.defaultPalette,
                    ) { prefs.defaultPalette = it }
                },
            )
            Divider()
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Text size", fontSize = 16.sp, modifier = Modifier.weight(1f))
                TextSizeStepper()
            }
        }

        Section("App") {
            ActionRow("Appearance", value = prefs.themeMode.label, onClick = {
                choice = Choice("Appearance", ThemeMode.entries.map { it.name to it.label }, prefs.themeMode.name) {
                    prefs.themeMode = ThemeMode.valueOf(it)
                }
            })
            Divider()
            ActionRow("Group sessions by", value = prefs.sessionGrouping.label, onClick = {
                choice = Choice(
                    "Group sessions by", SessionGrouping.entries.map { it.name to it.label }, prefs.sessionGrouping.name,
                ) { prefs.sessionGrouping = SessionGrouping.valueOf(it) }
            })
            Divider()
            ActionRow("Default sort", value = prefs.sessionSort.label, onClick = {
                choice = Choice("Default sort", SessionSort.entries.map { it.name to it.label }, prefs.sessionSort.name) {
                    prefs.sessionSort = SessionSort.valueOf(it)
                }
            })
        }
        Text(
            "ssh-to-go ${context.appVersionName()}", fontSize = 13.sp, color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
    }
}

/** − 14 + for the terminal's text size. Pinching a terminal changes the same value. */
@Composable
fun TextSizeStepper() {
    val prefs = SshToGoApplication.instance.prefs
    val size = prefs.terminalFontSizeSp
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            enabled = size > AppPreferences.TerminalFontSizeMinSp,
            onClick = { prefs.terminalFontSizeSp = kotlin.math.ceil(size) - 1 },
        ) { Icon(Icons.Filled.Remove, contentDescription = "Smaller text") }
        Text("${Math.round(size)}", fontSize = 16.sp)
        IconButton(
            enabled = size < AppPreferences.TerminalFontSizeMaxSp,
            onClick = { prefs.terminalFontSizeSp = kotlin.math.floor(size) + 1 },
        ) { Icon(Icons.Filled.Add, contentDescription = "Larger text") }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(
        title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
    )
    Surface(
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.padding(horizontal = 16.dp),
    ) { Column { content() } }
}

@Composable
private fun Divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
