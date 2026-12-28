package io.sshtogo.android.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.ui.icons.IconPickerSheet
import io.sshtogo.android.ui.icons.SessionTile
import io.sshtogo.android.ui.tags.TagEditorDialog
import io.sshtogo.android.ui.theme.statusColors

private enum class Asking { RENAME, TAGS, ICON, OFFLOAD, KILL, FORGET }

/**
 * Everything that can be done to one session. Used by the session list and,
 * with [inTerminal], by the terminal's menu, which passes its own [ownTty]
 * so "disconnect others" doesn't cut it off, and is told about renames and
 * endings so it can follow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionActionsSheet(
    vm: HomeViewModel,
    ref: SessionRef,
    onDismiss: () -> Unit,
    onOpen: (SessionItem) -> Unit = {},
    inTerminal: Boolean = false,
    ownTty: String = "",
    onRenamed: (SessionRef) -> Unit = {},
    onEnded: () -> Unit = {},
) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    val item = state.items.firstOrNull { it.ref == ref }
    var asking by remember { mutableStateOf<Asking?>(null) }
    val report = { what: String, error: String? -> if (error != null) context.toast("$what failed: $error") }

    val terminals = SshToGoApplication.instance.terminals
    val opened = SshToGoApplication.instance.openedSessions
    fun ended() {
        onEnded()
        terminals.close(vm.profile.id, ref)
        opened.close(vm.profile.id, ref)
    }

    if (item == null) {
        // Gone from the server while the sheet was open.
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    when (asking) {
        Asking.RENAME -> return RenameDialog(ref.name, onDismiss = onDismiss) { name ->
            onDismiss()
            vm.rename(ref, name) { new, error ->
                if (new != null) {
                    // Under the old name it must not reconnect.
                    terminals.close(vm.profile.id, ref)
                    onRenamed(ref.copy(name = new))
                    opened.rename(vm.profile.id, ref, ref.copy(name = new))
                } else report("Rename", error)
            }
        }
        Asking.TAGS -> return TagEditorDialog(
            sessionName = ref.name,
            current = item.tags,
            allTags = state.allTags,
            colors = state.tagColors,
            onSave = { tags -> onDismiss(); vm.setTags(ref, tags) { report("Saving tags", it) } },
            onSetColor = { tag, hue -> vm.setTagColor(tag, hue) { report("Colour change", it) } },
            onDismiss = onDismiss,
        )
        Asking.ICON -> return IconPickerSheet(
            ref.name, item.icon, onPick = { icon -> vm.setIcon(ref, icon) { report("Saving the icon", it) } }, onDismiss = onDismiss,
        )
        Asking.OFFLOAD -> return ConfirmDialog(
            "Offload ${ref.name}?",
            "Whatever is running in it stops. The folder and start command are kept, so you can resume it later.",
            "Offload",
            onConfirm = {
                onDismiss()
                vm.offload(ref) { ok, error -> if (ok != null) ended() else report("Offload", error) }
            },
            onDismiss = onDismiss,
        )
        Asking.KILL -> return ConfirmDialog(
            "Kill ${ref.name}?",
            "Whatever is running in it stops and the session is forgotten. It can't be resumed.",
            "Kill session",
            onConfirm = {
                onDismiss()
                vm.kill(ref) { ok, error -> if (ok != null) ended() else report("Kill", error) }
            },
            onDismiss = onDismiss,
        )
        Asking.FORGET -> return ConfirmDialog(
            "Forget ${ref.name}?", "Its saved folder and start command are dropped. It can't be resumed.", "Forget",
            onConfirm = { onDismiss(); vm.forget(ref) { _, error -> report("Forget", error) } },
            onDismiss = onDismiss,
        )
        null -> {}
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SessionTile(item.icon, 36.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        ref.name, fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val now = remember(state) { System.currentTimeMillis() }
                    val facts = listOfNotNull(
                        ref.host,
                        item.statusText(now),
                        if (!item.offloaded && item.createdMs > 0) "up ${shortAge(now - item.createdMs)}" else null,
                        when (item.clients) { 0 -> null; 1 -> "1 client"; else -> "${item.clients} clients" },
                        item.workingDir.ifEmpty { null },
                    )
                    Text(facts.joinToString(" · "), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StarButton(item.starred) { on -> vm.setStarred(ref, on) { report("Saving the favourite", it) } }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!inTerminal) {
                    BigAction(
                        if (item.offloaded) "Resume" else "Open",
                        if (item.offloaded) Icons.Outlined.PlayArrow else Icons.Outlined.Terminal,
                        Modifier.weight(1f),
                    ) { onDismiss(); onOpen(item) }
                }
                if (!item.offloaded) {
                    BigAction("Copy SSH", Icons.Outlined.ContentCopy, Modifier.weight(1f)) {
                        onDismiss()
                        vm.sshCommand(ref) { command, error ->
                            if (command != null) {
                                context.copyToClipboard(command)
                                context.toast("SSH command copied")
                            } else report("Copy", error)
                        }
                    }
                    BigAction("Duplicate", Icons.Outlined.FilterNone, Modifier.weight(1f)) {
                        onDismiss()
                        vm.duplicate(ref) { name, error ->
                            if (name != null) context.toast("Created $name") else report("Duplicate", error)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!item.offloaded) ActionRow("Rename", { asking = Asking.RENAME }, Icons.Outlined.Edit)
            ActionRow("Tags", { asking = Asking.TAGS }, Icons.Outlined.Sell, value = item.tags.joinToString(", "))
            ActionRow("Icon", { asking = Asking.ICON }, Icons.Outlined.Palette) { SessionTile(item.icon, 26.dp) }
            if (item.offloaded) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                ActionRow(
                    "Forget", { asking = Asking.FORGET }, Icons.Outlined.DeleteOutline,
                    color = MaterialTheme.colorScheme.error, value = "asks first",
                )
                return@Column
            }
            val keepAwake = { on: Boolean -> vm.setKeepAwake(ref, on) { report("Keep awake", it) } }
            ActionRow(
                "Keep awake", { keepAwake(!item.keepAwake) }, Icons.Outlined.LightMode,
                detail = "Never offload it for being idle",
            ) { Switch(checked = item.keepAwake, onCheckedChange = keepAwake) }

            // An open terminal is itself one of the clients.
            val others = item.clients - if (ownTty.isNotEmpty()) 1 else 0
            if (others > 0) {
                ActionRow(
                    if (ownTty.isEmpty()) "Disconnect clients" else "Disconnect other clients",
                    {
                        onDismiss()
                        vm.detachOthers(ref, ownTty) { n, error ->
                            if (n != null) context.toast("Disconnected $n") else report("Disconnect", error)
                        }
                    },
                    Icons.Outlined.PersonRemove, value = "$others",
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            ActionRow("Offload", { asking = Asking.OFFLOAD }, Icons.Outlined.NightsStay, value = "resume later")
            ActionRow(
                "Kill session", { asking = Asking.KILL }, Icons.Filled.Close,
                color = MaterialTheme.colorScheme.error, value = "asks first",
            )
        }
    }
}

@Composable
private fun BigAction(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, tint = statusColors.link, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    // Ready to type, with the cursor after the current name.
    var field by remember { mutableStateOf(TextFieldValue(current, TextRange(current.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val name = field.text
    val ok = name.isNotBlank() && name.trim() != current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename session") },
        text = {
            OutlinedTextField(
                field, { field = it }, singleLine = true, label = { Text("Name") },
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onRename(name.trim()) }) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
