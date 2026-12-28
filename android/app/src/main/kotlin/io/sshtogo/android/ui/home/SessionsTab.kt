package io.sshtogo.android.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.SessionGrouping
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.data.SessionSort
import io.sshtogo.android.ui.icons.SessionTile
import io.sshtogo.android.ui.tags.tagDotColor
import io.sshtogo.android.ui.tags.tagHue
import io.sshtogo.android.ui.tags.tagTextColor
import io.sshtogo.android.ui.theme.statusColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

private const val SCREENS_POLL_MS = 5_000L

/** Lines of a session's screen that fit on a thumbnail. */
const val TILE_LINES = 8

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsTab(
    vm: HomeViewModel,
    state: HomeState,
    query: String,
    onQuery: (String) -> Unit,
    onAddServer: () -> Unit,
    onOpenSession: (SessionRef) -> Unit,
    onNewSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = SshToGoApplication.instance.prefs
    var sorting by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<SessionRef?>(null) }
    // The offloaded session being resumed; blocks a second tap meanwhile.
    var resuming by remember { mutableStateOf<SessionRef?>(null) }

    // A remembered tag nobody carries any more would hide everything.
    val filter = prefs.sessionFilter.takeIf { it.startsWith(":") || it in state.allTags } ?: FILTER_ALL
    val shown = remember(state, filter, query, prefs.sessionSort, prefs.sessionGrouping) {
        groupSessions(
            state.items.filter { it.matches(filter) && it.matchesQuery(query) }, prefs.sessionSort, prefs.sessionGrouping,
        )
    }
    val now = remember(state) { System.currentTimeMillis() }

    fun open(item: SessionItem) {
        if (!item.offloaded) return onOpenSession(item.ref)
        if (resuming != null) return
        resuming = item.ref
        vm.resume(item.ref) { name, error ->
            resuming = null
            if (name != null) onOpenSession(item.ref.copy(name = name))
            else context.toast("Couldn't resume: $error")
        }
    }
    val star = { item: SessionItem, on: Boolean ->
        vm.setStarred(item.ref, on) { context.toast("Couldn't save the favourite: $it") }
    }

    actionsFor?.let { ref ->
        SessionActionsSheet(vm, ref, onOpen = { open(it) }, onDismiss = { actionsFor = null })
    }
    if (sorting) {
        ModalBottomSheet(onDismissRequest = { sorting = false }) {
            // Both lists don't fit on a phone held sideways.
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                @Composable
                fun title(text: String) = Text(
                    text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                @Composable
                fun option(label: String, selected: Boolean, pick: () -> Unit) =
                    ActionRow(label, onClick = { pick(); sorting = false }) {
                        if (selected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = statusColors.link)
                    }
                title("Group by")
                SessionGrouping.entries.forEach { option(it.label, it == prefs.sessionGrouping) { prefs.sessionGrouping = it } }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                title("Sort by")
                SessionSort.entries.forEach { option(it.label, it == prefs.sessionSort) { prefs.sessionSort = it } }
            }
        }
    }

    Box(modifier) {
        Column(Modifier.fillMaxSize()) {
            ScreenTitle("Sessions", subtitle = { ServerSwitcher(vm, onAddServer) }) {
                IconButton(onClick = { prefs.showThumbnails = !prefs.showThumbnails }) {
                    if (prefs.showThumbnails) Icon(Icons.AutoMirrored.Outlined.ViewList, contentDescription = "Show as list")
                    else Icon(Icons.Outlined.GridView, contentDescription = "Show thumbnails")
                }
                IconButton(onClick = { sorting = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Group and sort")
                }
            }
            SearchField(query, onQuery)
            FilterRow(state, filter) { prefs.sessionFilter = it }
            if (state.error != null && state.loaded) {
                Text(
                    "Not updating: ${state.error}", fontSize = 13.sp, color = MaterialTheme.colorScheme.error,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            when {
                !state.loaded -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (state.error == null) CircularProgressIndicator()
                    else {
                        Text("Can't reach ${vm.profile.name}", fontWeight = FontWeight.SemiBold)
                        Text(state.error, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { vm.refresh() }) { Text("Try again") }
                    }
                }
                shown.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val filtered = filter != FILTER_ALL || query.isNotBlank()
                    Text(
                        if (filtered) "No matching sessions" else "No sessions yet",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (filtered) {
                        TextButton(onClick = { prefs.sessionFilter = FILTER_ALL; onQuery("") }) { Text("Show all") }
                    }
                }
                else -> SessionGrid(
                    vm, shown, state.tagColors, state.items.distinctBy { it.ref.host }.size > 1, prefs.showThumbnails, now, resuming,
                    view = "$filter/$query/${prefs.sessionSort}/${prefs.sessionGrouping}",
                    onOpen = { open(it) }, onStar = star, onActions = { actionsFor = it.ref },
                )
            }
        }
        FloatingActionButton(
            onClick = onNewSession,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = "New session")
        }
    }
}

/** The server's name; tapping it offers the other servers. */
@Composable
private fun ServerSwitcher(vm: HomeViewModel, onAddServer: () -> Unit) {
    val store = SshToGoApplication.instance.profileStore
    val profiles by store.profiles.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Switch server") { open = true }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                vm.profile.name, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            profiles.forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.name) },
                    leadingIcon = {
                        if (p.id == vm.profile.id) Icon(Icons.Filled.Check, contentDescription = "Current")
                    },
                    onClick = { open = false; store.setActive(p.id) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Add server") },
                leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                onClick = { open = false; onAddServer() },
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val style = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (query.isEmpty()) {
                        Text("Search names, hosts, tags", style = style, color = MaterialTheme.colorScheme.outline)
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", Modifier.size(18.dp))
                    }
                }
            }
        },
    )
}

@Composable
private fun FilterRow(state: HomeState, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        @Composable
        fun chip(label: String, filter: String, dot: Color? = null, always: Boolean = false) {
            val n = state.items.count { it.matches(filter) }
            // Keep the selected one even at 0, or there is no way to turn it off.
            if (n > 0 || always || selected == filter) {
                Pill("$label $n", selected == filter, dot = dot, onClick = {
                    onSelect(if (selected == filter) FILTER_ALL else filter)
                })
            }
        }
        chip("All", FILTER_ALL, always = true)
        chip("Needs you", FILTER_NEEDS_YOU, always = true)
        chip("Working", FILTER_WORKING, always = true)
        chip("Favourites", FILTER_STARRED)
        state.allTags.forEach { chip(it, it, tagDotColor(tagHue(it, state.tagColors))) }
        if (state.allTags.isNotEmpty()) chip("Untagged", FILTER_UNTAGGED)
        chip("Offloaded", FILTER_OFFLOADED)
    }
}

/** The grouped sessions, one per row or as two columns of thumbnails. */
@Composable
private fun SessionGrid(
    vm: HomeViewModel,
    sections: List<SessionSection>,
    tagColors: Map<String, Int>,
    manyHosts: Boolean,
    thumbnails: Boolean,
    now: Long,
    resuming: SessionRef?,
    /** Filter, search, sort and grouping in one: a different one starts from the top. */
    view: String,
    onOpen: (SessionItem) -> Unit,
    onStar: (SessionItem, Boolean) -> Unit,
    onActions: (SessionItem) -> Unit,
) {
    val grid = rememberLazyGridState()
    // Saved, so coming back from a terminal keeps the scroll position.
    var lastView by rememberSaveable { mutableStateOf(view) }
    LaunchedEffect(view) {
        if (view != lastView) { lastView = view; grid.scrollToItem(0) }
    }
    val screens by vm.screens.collectAsState()
    if (thumbnails && !screens.unsupported) LoadVisibleScreens(vm, grid)

    LazyVerticalGrid(
        columns = GridCells.Fixed(if (thumbnails) 2 else 1),
        state = grid,
        // Room for the + button under the last row.
        contentPadding = if (thumbnails) PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp) else PaddingValues(bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(if (thumbnails) 10.dp else 0.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        sections.forEachIndexed { i, (title, items, group) ->
            // By position: the grid stays put at the top when the first section
            // changes, e.g. on the first favourite.
            item(key = "header$i", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Text(
                    title, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    color = if (group == SessionGroup.NEEDS_YOU) statusColors.waiting else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = if (thumbnails) 0.dp else 20.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(items, key = { "${it.offloaded}/${it.ref.host}/${it.ref.name}" }, contentType = { "session" }) { s ->
                val busy = resuming == s.ref
                if (thumbnails) {
                    SessionCard(s, screens.text[s.ref], screens.unsupported, now, busy, onOpen, onStar, onActions)
                } else {
                    SessionRow(s, tagColors, manyHosts, now, busy, onOpen, onStar, onActions)
                }
            }
        }
    }
}

/** Fetch the screens of the tiles in view, again every few seconds and when others scroll in. */
@Composable
private fun LoadVisibleScreens(vm: HomeViewModel, grid: LazyGridState) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm, grid, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                grid.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                    val (offloaded, host, name) = (info.key as String).split('/', limit = 3)
                        .takeIf { it.size == 3 } ?: return@mapNotNull null
                    if (offloaded == "true") null else SessionRef(host, name)
                }
            }.distinctUntilChanged().collectLatest { refs ->
                delay(150) // let a fling settle
                while (refs.isNotEmpty()) {
                    vm.loadScreens(refs)
                    delay(SCREENS_POLL_MS)
                }
            }
        }
    }
}

/** Marks a session that waits for an answer, wherever it is in the list. */
@Composable
private fun NeedsYouBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, color = statusColors.waiting,
        modifier = modifier.clip(RoundedCornerShape(50)).background(statusColors.waiting.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 1.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    s: SessionItem,
    tagColors: Map<String, Int>,
    manyHosts: Boolean,
    now: Long,
    busy: Boolean,
    onOpen: (SessionItem) -> Unit,
    onStar: (SessionItem, Boolean) -> Unit,
    onActions: (SessionItem) -> Unit,
) {
    val needsYou = s.group == SessionGroup.NEEDS_YOU
    Column {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onClick = { onOpen(s) }, onLongClick = { onActions(s) }, onLongClickLabel = "Actions")
                .heightIn(min = 64.dp).padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SessionTile(s.icon)
            Column(Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s.ref.name, fontFamily = FontFamily.Monospace, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    StatusDot(s.group)
                }
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Servers before v1.45 don't tell the app.
                    if (manyHosts || s.app.isEmpty()) {
                        Text(
                            s.ref.host, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                        )
                    }
                    if (s.app.isNotEmpty()) Text(s.app, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                    if (needsYou) NeedsYouBadge(s.statusText(now))
                    else Text(s.statusText(now), fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.tags.take(3).forEach { tag ->
                        Text(
                            tag, fontSize = 13.sp, maxLines = 1, color = tagTextColor(tagHue(tag, tagColors)),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            StarButton(s.starred) { onStar(s, it) }
            IconButton(onClick = { onActions(s) }) {
                Icon(
                    Icons.Filled.MoreVert, contentDescription = "Actions for ${s.ref.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionCard(
    s: SessionItem,
    screen: String?,
    unsupported: Boolean,
    now: Long,
    busy: Boolean,
    onOpen: (SessionItem) -> Unit,
    onStar: (SessionItem, Boolean) -> Unit,
    onActions: (SessionItem) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val needsYou = s.group == SessionGroup.NEEDS_YOU
    Column(
        Modifier.clip(shape)
            .border(1.dp, if (needsYou) statusColors.waiting else MaterialTheme.colorScheme.outlineVariant, shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(onClick = { onOpen(s) }, onLongClick = { onActions(s) }, onLongClickLabel = "Actions"),
    ) {
        // Always dark, like the terminals themselves.
        Box(Modifier.fillMaxWidth().height(110.dp).background(Color(0xFF0B0C0F)).padding(horizontal = 10.dp, vertical = 8.dp)) {
            val hint = when {
                s.offloaded -> listOf(s.workingDir, s.command).filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { "Offloaded" }
                unsupported -> "Previews need server v1.43 or later"
                screen == null -> ""
                screen.isBlank() -> "(empty screen)"
                else -> null
            }
            // The newest lines are at the bottom, so keep those that fit there.
            Text(
                hint ?: screen.orEmpty().lines().takeLast(TILE_LINES).joinToString("\n"),
                fontFamily = FontFamily.Monospace, fontSize = 8.sp, lineHeight = 11.sp,
                color = Color(if (hint == null) 0xFFC9CBD2 else 0xFF8D9099),
                softWrap = hint != null, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth(),
            )
            if (busy) CircularProgressIndicator(Modifier.size(22.dp).align(Alignment.Center), strokeWidth = 2.dp)
        }
        Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SessionTile(s.icon, 20.dp)
            Column(Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                Text(
                    s.ref.name, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (needsYou || s.group == SessionGroup.WORKING) {
                        Dot(s.group.color(), 8)
                        Spacer(Modifier.width(6.dp))
                    }
                    // The badge of the list doesn't fit here.
                    Text(
                        if (needsYou) s.statusText(now).replace("needs you", "waiting") else s.statusText(now),
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (needsYou) statusColors.waiting else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            StarButton(s.starred) { onStar(s, it) }
        }
    }
}
