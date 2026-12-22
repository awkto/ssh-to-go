package io.sshtogo.android.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.net.CreateSessionRequest

/**
 * New session. Everything has a default, so a repeat create is two taps.
 *
 *  - Host: see [pickHost]; [requestedHost] is set when opened from a host.
 *  - Name: blank uses the auto-name shown as the placeholder.
 *  - Directory: last used, else the server's new_session_dir. The server
 *    expands $name and $date; the preview under the field shows the result.
 *  - Start with: fills in the command, which stays editable. Dangerous mode
 *    adds or removes the agent's own flag in it.
 *  - Dangerous mode, throwaway and incognito are never remembered: each is a
 *    decision about this one session.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewSessionSheet(
    vm: HomeViewModel,
    requestedHost: String?,
    onCreated: (SessionRef) -> Unit,
    onDismiss: () -> Unit,
) {
    val prefs = SshToGoApplication.instance.prefs
    val state by vm.state.collectAsState()

    // The user's own pick; until then the default follows the rule, also when
    // the server's settings arrive after the sheet opened.
    var pickedHost by rememberSaveable { mutableStateOf<String?>(null) }
    val host = pickedHost
        ?: pickHost(state.hosts.map { it.name }, requestedHost, state.defaultHost, prefs.lastHost(vm.profile.id), state.items)

    var name by rememberSaveable { mutableStateOf("") }
    var typedDir by rememberSaveable { mutableStateOf<String?>(null) }
    val dir = typedDir ?: prefs.newSessionDir.ifBlank { state.settings.text("new_session_dir").ifBlank { "~/sessions/" } }
    var createDir by rememberSaveable { mutableStateOf(prefs.newSessionCreateDir) }
    var command by rememberSaveable {
        val last = prefs.newSessionCommand
        mutableStateOf(Agent.of(last)?.takeIf { it.isDangerous(last) }?.setDangerous(last, false) ?: last)
    }
    var throwaway by rememberSaveable { mutableStateOf(false) }
    var incognito by rememberSaveable { mutableStateOf(false) }
    var autoName by rememberSaveable { mutableStateOf(autoSessionName(false)) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val agent = Agent.of(command)
    val dangerous = agent?.isDangerous(command) == true
    // What $name will really expand to: the sanitized effective name.
    val effName = sanitizeSessionName(name).ifBlank { autoName }

    fun create() {
        creating = true
        error = null
        val req = CreateSessionRequest(
            name = name.trim().ifBlank { autoName },
            cwd = dir.trim(),
            createDir = createDir,
            command = command.trim(),
            throwaway = throwaway,
            incognito = incognito,
        )
        vm.createSession(host, req) { created, err ->
            creating = false
            if (created != null) {
                // Remembered as typed: the $name template is the useful
                // default, not what it expanded to this time.
                prefs.newSessionDir = dir.trim()
                prefs.newSessionCommand = command.trim()
                prefs.newSessionCreateDir = createDir
                onCreated(SessionRef(host, created))
            } else {
                error = err
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("New session", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    " on", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 3.dp),
                )
                HostPicker(host, state.hosts.map { it.name to it.online }, Modifier.weight(1f)) { pickedHost = it }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }

            Field("Name", name, { name = it; error = null }, placeholder = autoName)
            Field("Directory", dir, { typedDir = it }, placeholder = "~/")
            Preview("Opens in", dir, effName)

            Text("Start with", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Agent.entries.forEach { a ->
                    StartButton(a.label, a.logo, agent == a, Modifier.weight(1f)) { command = a.command }
                }
                StartButton("Shell", Icons.Outlined.Terminal, command.isBlank(), Modifier.weight(1f)) { command = "" }
            }

            Field("Command", command, { command = it }, placeholder = "Blank for a plain shell")
            Preview("Runs", command, effName)
            // Chips for commands the buttons above don't already cover.
            val recents = state.recentCommands.filter { rc -> Agent.entries.none { it.command == rc } }.take(6)
            if (recents.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    recents.forEach { rc ->
                        AssistChip(onClick = { command = rc }, label = { Text(rc.take(40), maxLines = 1) })
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).toggleable(
                    value = dangerous, enabled = agent != null, role = Role.Checkbox,
                    onValueChange = { on -> agent?.let { command = it.setDangerous(command, on) } },
                ).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = dangerous, onCheckedChange = null, enabled = agent != null,
                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.error, checkmarkColor = MaterialTheme.colorScheme.onError),
                )
                Column(Modifier.padding(start = 12.dp)) {
                    val color = MaterialTheme.colorScheme.onSurface
                    Text("Dangerous mode", fontSize = 15.sp, color = if (agent != null) color else color.copy(alpha = 0.5f))
                    Text(
                        agent?.effect ?: "Only for Claude, OpenCode and Codex",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Create folder", createDir, { createDir = !createDir })
                Pill("Throwaway", throwaway, {
                    throwaway = !throwaway
                    autoName = autoSessionName(throwaway)
                })
                Pill("Incognito", incognito, { incognito = !incognito })
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 14.sp) }

            Button(
                onClick = ::create, enabled = !creating && host.isNotEmpty(), shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(if (creating) "Creating…" else "Create and open", fontSize = 16.sp) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun HostPicker(host: String, hosts: List<Pair<String, Boolean>>, modifier: Modifier, onPick: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Choose host") { open = true }
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                host.ifEmpty { "no hosts" }, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            hosts.forEach { (h, online) ->
                DropdownMenuItem(
                    text = { Text(if (online) h else "$h (offline)") },
                    leadingIcon = { if (h == host) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                    onClick = { open = false; onPick(h) },
                )
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, placeholder: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // Above the field rather than inside it, so the placeholder shows.
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = value, onValueChange = onChange,
            placeholder = {
                Text(placeholder, fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = MaterialTheme.colorScheme.outline)
            },
            singleLine = true, shape = RoundedCornerShape(12.dp),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

/** What a field with $name or $date in it turns into. Nothing if it has neither. */
@Composable
private fun Preview(label: String, template: String, sessionName: String) {
    val expanded = expandVarsPreview(template, sessionName)
    if (expanded.isBlank() || expanded == template.trim()) return
    Text(
        "$label: $expanded", fontSize = 13.sp, fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StartButton(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.semantics { this.selected = selected },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(label, fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
    }
}

/** Web nsAutoName: 'session-'/'tmp-' + 4 random base36 chars. */
private fun autoSessionName(throwaway: Boolean): String {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    val suffix = (1..4).map { alphabet.random() }.joinToString("")
    return (if (throwaway) "tmp-" else "session-") + suffix
}

/** Mirrors the server's sanitizeSessionName enough for the preview: trim, whitespace runs -> '-'. */
private fun sanitizeSessionName(s: String): String = s.trim().replace(Regex("[ \t]+"), "-")

// $name / $date preview — a deliberately small mirror of
// internal/sessionvars (Go), same as the web form keeps its own. PREVIEW
// ONLY: the server does the substitution that creates the session. Keep the
// rules in step: same two variables, same word boundary ($nameless is not
// $name), ${name} form supported, and every OTHER $-form left alone for the
// remote shell.
private val NS_VARS = listOf("name", "date")

private fun expandVarsPreview(s: String, sessionName: String): String {
    val src = s.trim()
    if ('$' !in src) return src
    fun valueOf(v: String): String =
        if (v == "name") sessionName else java.time.LocalDate.now().toString()
    fun isIdent(c: Char) = c.isLetterOrDigit() || c == '_'
    val out = StringBuilder(src.length)
    var i = 0
    while (i < src.length) {
        val c = src[i]
        if (c == '$' && i + 1 < src.length) {
            if (src[i + 1] == '{') {
                val end = src.indexOf('}', i + 2)
                if (end > 0 && src.substring(i + 2, end) in NS_VARS) {
                    out.append(valueOf(src.substring(i + 2, end)))
                    i = end + 1
                    continue
                }
            } else {
                val v = NS_VARS.firstOrNull { name ->
                    src.startsWith(name, i + 1) &&
                        (i + 1 + name.length >= src.length || !isIdent(src[i + 1 + name.length]))
                }
                if (v != null) {
                    out.append(valueOf(v))
                    i += 1 + v.length
                    continue
                }
            }
        }
        out.append(c)
        i++
    }
    return out.toString()
}

