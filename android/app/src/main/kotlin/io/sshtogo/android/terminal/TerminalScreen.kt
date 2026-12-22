package io.sshtogo.android.terminal

import android.content.ClipboardManager
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.AppPreferences
import io.sshtogo.android.data.ServerProfile
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.ui.home.ActionRow
import io.sshtogo.android.ui.home.Dot
import io.sshtogo.android.ui.home.HomeViewModel
import io.sshtogo.android.ui.home.PollWhileVisible
import io.sshtogo.android.ui.home.SessionActionsSheet
import io.sshtogo.android.ui.home.SessionItem
import io.sshtogo.android.ui.home.TextSizeStepper
import io.sshtogo.android.ui.home.color
import io.sshtogo.android.ui.home.copyToClipboard
import io.sshtogo.android.ui.home.homeViewModel
import io.sshtogo.android.ui.home.statusText
import io.sshtogo.android.ui.home.toast
import io.sshtogo.android.ui.theme.statusColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private val SessionRefSaver = listSaver<SessionRef, String>(
    save = { listOf(it.host, it.name) },
    restore = { SessionRef(it[0], it[1]) },
)

/**
 * The sideways swipe between sessions. [offset] is how far the current page
 * is from its place, in px; the neighbour it uncovers sits one page away.
 */
private class PagerDrag {
    var offset by mutableFloatStateOf(0f)
    var pageWidth = 0f
    var job: Job? = null

    /** Where a running animation is going, so a new swipe can start from there. */
    var settlingTo: SessionRef? = null

    /** +1 = next session showing, -1 = previous, 0 = neither. */
    val side by derivedStateOf { if (offset < 0) 1 else if (offset > 0) -1 else 0 }
}

/**
 * Terminals of the sessions opened in this app run.
 *
 *  - Swipe sideways: the terminal follows the finger to the next or previous
 *    open session, or springs back.
 *  - Pull the top bar down, or tap the title: the terminal shrinks into a
 *    card and the list of open sessions shows behind it. Tap a session to
 *    switch, tap the card or push it up to return.
 *  - Back goes to the full session list. Sessions keep running.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TerminalScreen(profile: ServerProfile, initial: SessionRef, onBack: () -> Unit) {
    val app = SshToGoApplication.instance
    val context = LocalContext.current
    val opened = app.openedSessions
    val vm = homeViewModel(profile)
    val scope = rememberCoroutineScope()

    var current by rememberSaveable(stateSaver = SessionRefSaver) { mutableStateOf(initial) }
    // Also after process death, when the opened set starts out empty.
    remember(profile.id) { opened.markOpened(profile.id, current) }
    val list = opened.list(profile.id)

    // One live session per opened name for as long as this screen exists, so
    // swiping back to one needs no reconnect. Created on first showing.
    val holders = remember(profile.id) { mutableMapOf<SessionRef, SessionHolder>() }
    val ctrl = remember { StickyCtrl() }
    fun holderFor(ref: SessionRef) = holders.getOrPut(ref) {
        val client = ViewBackedSessionClient()
        SessionHolder(RelayTerminalSession(profile, ref.host, ref.name, client), client)
    }
    DisposableEffect(profile.id) {
        onDispose { holders.values.forEach { it.session.finishIfRunning() } }
    }

    // Close every socket when the app goes to the background and reopen them
    // on return, for all open sessions and not only the visible one: a swipe
    // must never land on a connection that died while the phone was asleep.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, holders) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> holders.values.forEach { it.session.pause() }
                Lifecycle.Event.ON_RESUME -> holders.values.forEach { it.session.resume() }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Reconnect at once instead of waiting out a backoff. No-op when connected.
    LaunchedEffect(current) { holders[current]?.session?.resume() }

    val drag = remember { PagerDrag() }
    // Reads the set afresh: gesture handlers outlive the composition they
    // were created in, and `list` with it.
    fun neighbour(side: Int): SessionRef? {
        val now = opened.list(profile.id)
        val i = now.indexOf(current)
        return if (now.size < 2 || i < 0) null else now[(i + side).mod(now.size)]
    }
    fun showNow(ref: SessionRef) {
        drag.job?.cancel()
        drag.settlingTo = null
        drag.offset = 0f
        current = ref
        ctrl.armed = false
    }
    /** Leave [ref]: show another open session, or go back if it was the last one. */
    fun drop(ref: SessionRef) {
        val next = if (ref == current) neighbour(1) else current
        holders.remove(ref)?.session?.finishIfRunning()
        if (next == null) {
            onBack()
        } else if (next != current) {
            showNow(next)
        }
        opened.close(profile.id, ref)
    }

    // 0 = terminal fills the screen, 1 = only its title bar is left at the
    // bottom, under the open sessions. It never rests in between.
    var pull by remember { mutableFloatStateOf(0f) }
    var pullJob by remember { mutableStateOf<Job?>(null) }
    var overview by rememberSaveable { mutableStateOf(false) }
    var height by remember { mutableFloatStateOf(1f) }
    var headerPx by remember { mutableFloatStateOf(0f) }
    val statusBarPx by rememberUpdatedState(WindowInsets.statusBars.getTop(LocalDensity.current))
    val navBarPx by rememberUpdatedState(WindowInsets.navigationBars.getBottom(LocalDensity.current))
    // How much of the terminal stays visible when it is all the way down.
    fun peekPx() = (headerPx - statusBarPx) * CARD_SCALE + navBarPx
    fun travelPx() = (height - peekPx()).coerceAtLeast(1f)
    val imm = remember { context.getSystemService(InputMethodManager::class.java) }
    fun hideKeyboard() {
        holders[current]?.client?.view?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }
    fun settlePull(open: Boolean, velocity: Float = 0f) {
        overview = open
        if (open) hideKeyboard()
        pullJob?.cancel()
        pullJob = scope.launch {
            animate(pull, if (open) 1f else 0f, velocity, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)) { v, _ ->
                pull = v.coerceIn(0f, 1f)
            }
        }
    }
    LaunchedEffect(Unit) { if (overview) pull = 1f }
    val dragPull = Modifier.pointerInput(Unit) {
        // Fed with the distance covered: the header moves with the finger,
        // so positions measured inside it barely change.
        val velocity = VelocityTracker()
        var travel = 0f
        var startAt = 0L
        var lastAt = 0L
        var dragging = false
        val flickPx = 500.dp.toPx()
        fun finish() {
            dragging = false
            val v = flickSpeed(velocity.calculateVelocity().y, travel, lastAt - startAt)
            // A flick decides by its direction, a slow drag by covering a
            // fifth of the way from where it started.
            settlePull(open = if (abs(v) > flickPx) v > 0 else pull > if (overview) 0.8f else 0.2f, velocity = v / travelPx())
        }
        try {
            detectVerticalDragGestures(
                onDragStart = { dragging = true; pullJob?.cancel(); velocity.resetTracking(); travel = 0f; startAt = 0L },
                onDragEnd = ::finish,
                onDragCancel = ::finish,
            ) { change, dy ->
                change.consume()
                pull = (pull + dy / travelPx()).coerceIn(0f, 1f)
                change.historical.forEach {
                    velocity.addPosition(it.uptimeMillis, Offset(0f, travel + it.position.y - change.previousPosition.y))
                }
                travel += dy
                if (startAt == 0L) startAt = change.previousUptimeMillis
                lastAt = change.uptimeMillis
                velocity.addPosition(change.uptimeMillis, Offset(0f, travel))
            }
        } finally {
            // What was being dragged left the screen mid-gesture.
            if (dragging) finish()
        }
    }

    BackHandler(enabled = overview) { settlePull(open = false) }
    // Keys from a physical keyboard go to whatever has focus, which would
    // otherwise be the back arrow. Doesn't open the on-screen keyboard.
    LaunchedEffect(current, overview) {
        withFrameNanos {} // the view exists once the page has been laid out
        if (!overview) holders[current]?.client?.view?.requestFocus()
    }

    var menu by rememberSaveable { mutableStateOf(false) }
    var textMenu by rememberSaveable { mutableStateOf(false) }
    if (menu) {
        val ref = current
        SessionActionsSheet(
            vm, ref, onDismiss = { menu = false }, inTerminal = true,
            ownTty = holders[ref]?.session?.ttyPath().orEmpty(),
            onRenamed = { new ->
                // The old name must not reconnect: attaching creates what's missing.
                holders.remove(ref)?.session?.finishIfRunning()
                opened.rename(profile.id, ref, new)
                if (current == ref) showNow(new)
            },
            onEnded = { drop(ref) },
        )
    }
    if (textMenu) TextSheet(current, onDismiss = { textMenu = false })

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) },
    ) {
        if (pull > 0f) {
            OpenSessions(
                vm, list, current,
                onPick = { ref -> if (ref != current) showNow(ref); settlePull(open = false) },
                onClose = { drop(it) },
                onAll = onBack,
                bottomSpace = with(LocalDensity.current) { peekPx().toDp() } + 16.dp,
                modifier = Modifier.graphicsLayer { alpha = 0.3f + 0.7f * pull },
            )
        }

        val gapPx = with(LocalDensity.current) { 16.dp.toPx() }
        val flickPx = with(LocalDensity.current) { 500.dp.toPx() }
        Column(
            Modifier
                .fillMaxSize()
                // Only drawn smaller, not laid out again: resizing the
                // terminal would resize the tmux window for everyone.
                .graphicsLayer {
                    val scale = 1f - (1f - CARD_SCALE) * pull
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = scale
                    scaleY = scale
                    // The card leaves out the strip behind the status bar.
                    val cut = statusBarPx * pull
                    translationY = travelPx() * pull - cut * scale
                    shape = CardShape(cut, 28.dp.toPx() * pull)
                    clip = pull > 0f
                }
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .onSizeChanged { drag.pageWidth = it.width + gapPx }
                    .pointerInput(Unit) {
                        // Watches touches before the terminal sees them and
                        // takes over only once a drag is clearly sideways;
                        // everything else is left for scrolling and selection.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (neighbour(1) == null) return@awaitEachGesture
                            val velocity = VelocityTracker()
                            velocity.addPointerInputChange(down)
                            var dx = 0f
                            var dy = 0f
                            var ours = false
                            var upAt = down.uptimeMillis
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                velocity.addPointerInputChange(change)
                                upAt = change.uptimeMillis
                                if (!change.pressed) {
                                    if (ours) change.consume()
                                    break
                                }
                                val d = change.positionChange()
                                if (!ours) {
                                    if (event.changes.count { it.pressed } > 1) break // pinch
                                    dx += d.x
                                    dy += d.y
                                    val slop = viewConfiguration.touchSlop
                                    if (abs(dx) <= slop && abs(dy) <= slop) continue
                                    if (abs(dx) <= abs(dy) * 1.25f) break // the terminal's
                                    ours = true
                                    drag.job?.cancel()
                                    // Caught mid-animation: carry on from the page it was heading for.
                                    drag.settlingTo?.let {
                                        val from = drag.side
                                        current = it
                                        drag.offset += from * drag.pageWidth
                                        drag.settlingTo = null
                                    }
                                }
                                change.consume()
                                dx += d.x
                                drag.offset = (drag.offset + d.x).coerceIn(-drag.pageWidth, drag.pageWidth)
                            }
                            if (!ours) return@awaitEachGesture
                            val v = flickSpeed(velocity.calculateVelocity().x, dx, upAt - down.uptimeMillis)
                            // A flick goes the way it was made, also when it
                            // caught the previous one still sliding; flicking
                            // back cancels. A slow drag decides by distance.
                            val side = when {
                                abs(v) > flickPx -> if (v * dx <= 0) 0 else if (v < 0) 1 else -1
                                abs(drag.offset) > drag.pageWidth * 0.3f -> drag.side
                                else -> 0
                            }
                            val target = if (side != 0) neighbour(side) else null
                            drag.settlingTo = target
                            drag.job = scope.launch {
                                animate(
                                    drag.offset, if (target != null) -side * drag.pageWidth else 0f, v,
                                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f),
                                ) { value, _ -> drag.offset = value }
                                if (target != null) showNow(target)
                            }
                        }
                    },
            ) {
                val side = drag.side
                val pages = listOfNotNull(current, if (side != 0) neighbour(side) else null).distinct()
                pages.forEach { ref ->
                    // Keyed, so the page that slides in is the same one that stays.
                    key(ref) {
                        val place = if (ref == current) 0 else side
                        Column(
                            Modifier.fillMaxSize().graphicsLayer { translationX = drag.offset + place * drag.pageWidth },
                        ) {
                            TerminalHeader(
                                ref, list.indexOf(ref) + 1, list.size, dragPull.onSizeChanged { headerPx = it.height.toFloat() },
                                onTitle = { settlePull(open = true) },
                                onBack = onBack,
                                onText = { textMenu = true },
                                onMenu = { menu = true },
                            )
                            SessionTerminal(holderFor(ref), ref, ctrl)
                        }
                    }
                }
            }

            val imeVisible by rememberUpdatedState(WindowInsets.isImeVisible)
            val send = { text: String -> holders[current]?.session?.write(text); ctrl.armed = false }
            KeyBar(
                ctrl,
                onText = send,
                onKeyCode = { code -> holders[current]?.client?.view?.handleKeyCode(code, 0); ctrl.armed = false },
                onPaste = {
                    val text = context.clipboardText()
                    if (text.isNullOrEmpty()) context.toast("Clipboard is empty")
                    else holders[current]?.session?.emulator?.paste(text)
                },
                onKeyboard = {
                    if (imeVisible) hideKeyboard()
                    else holders[current]?.client?.view?.let { it.requestFocus(); imm.showSoftInput(it, 0) }
                },
            )
        }

        if (pull > 0.8f) {
            // Behind the system's navigation bar: no cut-off terminal lines.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(CARD_SCALE)
                    .height(with(LocalDensity.current) { navBarPx.toDp() })
                    .graphicsLayer { alpha = (pull - 0.8f) * 5f }
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            )
        }
        if (overview) {
            // Over the card, so touches on it bring it back instead of
            // reaching the terminal.
            val top = with(LocalDensity.current) { travelPx().toDp() }
            Box(
                Modifier.padding(top = top).fillMaxSize().then(dragPull)
                    .pointerInput(Unit) { detectTapGestures { settlePull(open = false) } },
            )
        }
    }
}

/**
 * Speed of a finished gesture in px/s. When the phone drops frames the
 * tracker gets too few samples and says 0; a short gesture then goes by its
 * average speed.
 */
private fun flickSpeed(tracked: Float, travel: Float, ms: Long): Float =
    if (tracked != 0f || ms !in 1..250) tracked else travel * 1000 / ms

/** How small the terminal gets on its way down. */
private const val CARD_SCALE = 0.92f

/** A rounded rectangle that starts [cut] px below the top. */
private class CardShape(private val cut: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(0f, cut, size.width, size.height, CornerRadius(radius)))
}

@Composable
private fun TerminalHeader(
    ref: SessionRef,
    position: Int,
    count: Int,
    dragPull: Modifier,
    onTitle: () -> Unit,
    onBack: () -> Unit,
    onText: () -> Unit,
    onMenu: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).then(dragPull).statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.padding(top = 4.dp).size(36.dp, 4.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "All sessions")
            }
            Column(
                Modifier.weight(1f).clickable(onClickLabel = "Show open sessions", onClick = onTitle)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                Text(ref.name, fontFamily = FontFamily.Monospace, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (count > 1) "${ref.host} · $position of $count" else ref.host,
                    fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onText) { Icon(Icons.Outlined.TextFields, contentDescription = "Text size and theme") }
            IconButton(onClick = onMenu) { Icon(Icons.Filled.MoreVert, contentDescription = "Session actions") }
        }
    }
}

/** The list behind the shrunken terminal. */
@Composable
private fun OpenSessions(
    vm: HomeViewModel,
    list: List<SessionRef>,
    current: SessionRef,
    onPick: (SessionRef) -> Unit,
    onClose: (SessionRef) -> Unit,
    onAll: () -> Unit,
    bottomSpace: Dp,
    modifier: Modifier = Modifier,
) {
    PollWhileVisible(vm)
    val state by vm.state.collectAsState()
    val now = remember(state) { System.currentTimeMillis() }
    val items: Map<SessionRef, SessionItem> = remember(state) { state.items.associateBy { it.ref } }
    val manyHosts = list.map { it.host }.distinct().size > 1

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Open sessions", fontSize = 21.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = onAll) { Text("All sessions", color = statusColors.link) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = bottomSpace)) {
            items(list, key = { "${it.host}/${it.name}" }) { ref ->
                val item = items[ref]
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(ref) }.heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dot(item?.group?.color() ?: statusColors.idle)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(ref.name, fontFamily = FontFamily.Monospace, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val status = item?.statusText(now) ?: "ended"
                        Text(
                            if (manyHosts) "${ref.host} · $status" else status,
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (ref == current) Text("Showing", fontSize = 14.sp, color = statusColors.link)
                    IconButton(onClick = { onClose(ref) }) {
                        Icon(
                            Icons.Filled.Close, contentDescription = "Close ${ref.name} here (it keeps running)",
                            modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

/** Text size for every terminal, colours for this session. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextSheet(ref: SessionRef, onDismiss: () -> Unit) {
    val prefs = SshToGoApplication.instance.prefs
    val selected = prefs.paletteFor(ref.host, ref.name)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Text size", fontSize = 16.sp, modifier = Modifier.weight(1f))
                TextSizeStepper()
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Text(
                "Theme for ${ref.name}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            TerminalPalette.entries.forEach { palette ->
                ActionRow(palette.displayName, onClick = { prefs.setPaletteFor(ref.host, ref.name, palette.name) }) {
                    if (palette.name == selected) {
                        Icon(Icons.Filled.Check, contentDescription = "Selected", tint = statusColors.link)
                    }
                    Spacer(Modifier.size(12.dp))
                    Dot(Color(palette.backgroundColor), 18)
                }
            }
        }
    }
}

private fun android.content.Context.clipboardText(): String? =
    getSystemService(ClipboardManager::class.java).primaryClip
        ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()

/**
 * Renders one tmux session from the screen-level cache. The session (its relay
 * WebSocket + emulator + scrollback) is owned by [holder] and outlives this
 * composable, so swiping away and back re-attaches a fresh TerminalView to the
 * still-connected session — TerminalSession.updateSize just resizes the existing
 * emulator, so the buffer re-renders instantly with no reconnect or replay.
 */
@Composable
private fun SessionTerminal(holder: SessionHolder, ref: SessionRef, ctrl: StickyCtrl) {
    val session = holder.session
    val sessionClient = holder.client
    // Read the per-session palette name from the state-backed prefs map so
    // a change in the palette picker recomposes this view (and we'll push
    // the new colours into the live emulator via the update block below).
    val prefs = SshToGoApplication.instance.prefs
    val paletteName = prefs.paletteFor(ref.host, ref.name)
    val fontSize = prefs.terminalFontSizeSp
    val palette = remember(paletteName) { TerminalPalette.fromName(paletteName) }

    // Detach the view on dispose but keep the session alive — it's owned by the
    // screen-level cache and finished only when the whole screen closes.
    DisposableEffect(session) {
        onDispose { sessionClient.view = null }
    }

    // Pause/resume across screen-off/on is handled at the screen level (over
    // the whole session cache), not per-page — see TerminalScreen.

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                // Apply the per-session palette to the global COLOR_SCHEME
                // BEFORE the emulator is created — the emulator copies from
                // COLOR_SCHEME at init, so this baked-in palette will stick.
                palette.apply()
                TerminalView(context, null).apply {
                    // Use the palette's own background so the whole terminal area
                    // (incl. padding) matches the theme — important for light/white
                    // and gray palettes, which otherwise show the app surface colour.
                    setBackgroundColor(palette.backgroundColor)
                    applyTextSize(fontSize)
                    setTypeface(Typeface.MONOSPACE)
                    setTerminalViewClient(ComposeTerminalViewClient(this, prefs, ctrl))
                    attachSession(session)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    sessionClient.view = this
                }
            },
            update = { view ->
                view.applyTextSize(fontSize)
                // The palette goes in through a shared default that each
                // emulator copies, so set that, then reset this one's colours.
                // Only on a change: a reset also drops colours a program set.
                if (sessionClient.paletteName != paletteName) {
                    sessionClient.paletteName = paletteName
                    palette.apply()
                    view.setBackgroundColor(palette.backgroundColor)
                    view.currentSession?.emulator?.let { em ->
                        em.mColors.reset()
                        view.onScreenUpdated()
                    }
                }
            },
        )
    }
}

/**
 * Screen-scoped owner of a session's relay + client so it survives the pager
 * disposing and recreating its page during swipes.
 */
private class SessionHolder(
    val session: RelayTerminalSession,
    val client: ViewBackedSessionClient,
)

/** Set the text size unless the view already has it: setting it rebuilds the renderer. */
private fun TerminalView.applyTextSize(sp: Float) {
    val px = (sp * resources.displayMetrics.scaledDensity).toInt()
    if (tag == px) return
    tag = px
    setTextSize(px)
}

/**
 * Bridges TerminalView's input events back into the session, and
 * translates pinch-zoom scale changes into actual font-size changes.
 */
private class ComposeTerminalViewClient(
    private val view: TerminalView,
    private val prefs: AppPreferences,
    private val ctrl: StickyCtrl,
) : TerminalViewClient {

    // TerminalView accumulates pinch scale into mScaleFactor and reports the
    // running total here. We treat the report as "scale relative to last
    // call" and translate that delta into a font-size change.
    private var lastReportedScale: Float = 1f

    override fun onScale(scale: Float): Float {
        if (scale <= 0f) return scale
        val delta = scale / lastReportedScale
        lastReportedScale = scale

        prefs.terminalFontSizeSp = prefs.terminalFontSizeSp * delta
        view.applyTextSize(prefs.terminalFontSizeSp)
        return scale
    }

    override fun onSingleTapUp(e: MotionEvent) {
        // Bring up the soft keyboard.
        val imm = view.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
            as? android.view.inputmethod.InputMethodManager
        view.requestFocus()
        imm?.showSoftInput(view, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = true
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
    override fun isTerminalViewSelected(): Boolean = true

    override fun copyModeChanged(copyMode: Boolean) {}

    override fun onKeyDown(keyCode: Int, e: KeyEvent, s: TerminalSession): Boolean = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent): Boolean = false

    override fun readControlKey(): Boolean = ctrl.armed
    override fun readAltKey(): Boolean = false
    override fun readShiftKey(): Boolean = false
    override fun readFnKey(): Boolean = false

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, s: TerminalSession): Boolean {
        ctrl.armed = false // the caller has already read it for this key
        return false
    }

    override fun onEmulatorSet() {}

    override fun logError(tag: String, message: String) { android.util.Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { android.util.Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { android.util.Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { android.util.Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { android.util.Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
        android.util.Log.e(tag, message, e)
    }
    override fun logStackTrace(tag: String, e: Exception) { android.util.Log.e(tag, "", e) }
}

/**
 * A session client that forwards onTextChanged → view.onScreenUpdated()
 * so the AndroidView actually invalidates and repaints. Without this the
 * emulator parses bytes happily but nothing visible ever changes.
 */
private class ViewBackedSessionClient : TerminalSessionClient {
    @Volatile var view: TerminalView? = null

    /** Palette last applied to the emulator. */
    var paletteName: String? = null

    private val context get() = SshToGoApplication.instance

    override fun onTextChanged(s: TerminalSession) {
        view?.onScreenUpdated()
    }
    override fun onTitleChanged(s: TerminalSession) {}
    override fun onSessionFinished(s: TerminalSession) {}
    override fun onCopyTextToClipboard(s: TerminalSession, text: String) = context.copyToClipboard(text)
    override fun onPasteTextFromClipboard(s: TerminalSession?) {
        context.clipboardText()?.takeIf { it.isNotEmpty() }?.let { s?.emulator?.paste(it) }
    }
    override fun onBell(s: TerminalSession) {}
    override fun onColorsChanged(s: TerminalSession) {
        view?.onScreenUpdated()
    }
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun setTerminalShellPid(s: TerminalSession, pid: Int) {}
    override fun getTerminalCursorStyle(): Int? = null

    override fun logError(tag: String, message: String) { android.util.Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { android.util.Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { android.util.Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { android.util.Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { android.util.Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
        android.util.Log.e(tag, message, e)
    }
    override fun logStackTrace(tag: String, e: Exception) { android.util.Log.e(tag, "", e) }
}
