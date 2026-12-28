package io.sshtogo.android.terminal

import android.os.Handler
import android.os.Looper
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import io.sshtogo.android.data.ServerProfile
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * A TerminalSession that pipes the emulator's I/O through ssh-to-go's
 * /ws/{host}/{session} relay instead of a local PTY.
 *
 * Attaches with mode=control — the tmux control-mode pipeline the web
 * client has defaulted to since the control-mode rewrite: history is
 * prefilled over the control channel and live output streams as %output
 * events, so reconnects prefill cleanly instead of replaying capture-pane
 * repaints over existing scrollback.
 *
 * Wire protocol:
 *  - Binary frames are raw terminal bytes (server → client = tmux output,
 *    client → server = user input).
 *  - Text frames are JSON control messages:
 *      {"type":"tty",  "tty":"..."}          (informational; sent on attach)
 *      {"type":"kicked"}                     (another client took over)
 *      {"type":"terminated","reason":"..."}  (session deliberately killed/offloaded)
 *      {"type":"winsize","cols":C,"rows":R}  (another client resized the tmux
 *                                             window; match our grid to it — #80)
 *      {"type":"ready"}                      (the history has been sent)
 *      {"type":"resize","cols":C,"rows":R}   (sent by us on size change)
 *  - Close codes 4000 (session ended), 4001 (kicked) and 4002 (terminated)
 *    are FINAL — reconnecting after them would run new-session -A and
 *    resurrect a session someone just deliberately killed.
 *  - mouse=off disables tmux mouse mode so swipes aren't forwarded into
 *    copy-mode (smooth scroll comes from the view layer).
 */
class RelayTerminalSession(
    private val profile: ServerProfile,
    private val hostName: String,
    private val sessionName: String,
    client: TerminalSessionClient,
    /** [getEmulator] returns another one from now on. Main thread. */
    private val onEmulatorReplaced: () -> Unit,
) : TerminalSession(SCROLLBACK_ROWS, client) {

    private companion object {
        /**
         * Terminal-report replies the termux emulator auto-generates (never
         * typed by a user): primary/secondary device attributes (CSI ? … c,
         * CSI > … c), cursor-position reports incl. DECXCPR (CSI [?] r;c[;p] R
         * — digits required, so the bare F-key shape ESC[R passes through),
         * and DSR-ok (CSI 0 n). Kept in sync with reportReplyRegex in
         * web/static/js/terminal.js.
         */
        val REPORT_REPLY = Regex(
            "\u001B\\[\\?[0-9;]*c|\u001B\\[>[0-9;]*c|\u001B\\[\\??[0-9]+;[0-9]+(?:;[0-9]+)?R|\u001B\\[0n"
        )

        /**
         * Relay close codes that mean the session is over on purpose:
         * 1000 clean close, 4000 session ended, 4001 kicked by another
         * client, 4002 deliberately killed/offloaded. Never reconnect after
         * these — the control-mode attach (new-session -A) would resurrect
         * the session.
         */
        val FINAL_CLOSE_CODES = setOf(1000, 4000, 4001, 4002)

        /** Rows kept above the screen. No more than that is asked for on attach either. */
        const val SCROLLBACK_ROWS = 2000

        /** Show what has arrived if a server doesn't say it is ready: an older one with an empty session. */
        const val READY_TIMEOUT_MS = 1500L

        /** The server's switch to the alternate screen ahead of the history: private modes only. */
        val PREAMBLE = Regex("(?:\u001B\\[\\?[0-9]+h)+")

        /** One for all sessions: each client brings its own threads. */
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .pingInterval(20, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS) // no read timeout for long-lived ws
                .build()
        }

        /** Max size of one queued output chunk (giant frames are pre-sliced). */
        const val PUMP_CHUNK = 32 * 1024

        /** Bytes the pump parses per main-loop pass before yielding to input/draw. */
        const val PUMP_BUDGET = 64 * 1024
    }

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var ws: WebSocket? = null

    @Volatile
    private var hostTty: String? = null

    @Volatile
    private var lastCols: Int = 0

    @Volatile
    private var lastRows: Int = 0

    @Volatile
    private var lastCellW: Int = 0

    @Volatile
    private var lastCellH: Int = 0

    /**
     * The grid follows a window size another client set (see [applyWinsize]).
     * Changes of the view are still declared to the server, but leave the grid
     * alone. Main thread.
     */
    private var foreignSize = false

    /**
     * Every connection starts with the session's history. It is parsed into
     * this emulator, off screen, and takes the place of the one shown when it
     * is complete, so the last known screen stays up until then and nothing
     * scrolls by. Null when the shown one is up to date. Main thread.
     */
    private var staged: TerminalEmulator? = null

    private val commitLate = Runnable { enqueueAction { commit() } }

    /** True after the first successful open — a later open is a reconnect. */
    @Volatile
    private var connectedOnce = false

    /** Set when finishIfRunning() is called — no reconnect after a user-initiated close. */
    @Volatile
    private var userClosed = false

    /**
     * Set when the relay closed with a FINAL code (session ended, kicked,
     * killed/offloaded). Gates resume() as well as the backoff: swiping back
     * to this page must not reconnect either — new-session -A would
     * resurrect the session. Cleared only by recreating the holder (reopen
     * from the dashboard).
     */
    @Volatile
    private var sessionOver = false

    /** Number of consecutive failed reconnects; resets on a healthy onOpen. */
    @Volatile
    private var retryCount = 0

    /** Pending reconnect timer (so we can cancel it on user-initiated close). */
    @Volatile
    private var reconnectRunnable: Runnable? = null

    /**
     * True once the emulator has initialised and made its first connect().
     * Gates lifecycle-driven resume() so a spurious ON_RESUME during initial
     * layout (which fires before initializeEmulator) can't open a second socket.
     */
    @Volatile
    private var emulatorReady = false

    // ── Output pump ──────────────────────────────────────────────────────
    // Incoming terminal data is NOT appended to the emulator directly. A
    // heavy session's control-mode history prefill arrives as ONE WebSocket
    // frame that can run to megabytes (a long Claude session's transcript),
    // and parsing it in a single main-thread pass blocks input dispatch past
    // the ~5s ANR threshold — the "terminal freezes, then Android offers to
    // close the app" failure on opening such a session. (The legacy PTY
    // pipeline had the same failure intermittently: the history arrived as a
    // flood of 32KB frames, i.e. hundreds of queued main-thread posts.)
    //
    // Instead, everything the emulator must see IN ORDER — output bytes,
    // notices, and order-sensitive actions like the winsize resize — goes
    // through [pending], and [pump] processes a bounded budget per main-loop
    // pass, re-posting itself while work remains so input events and drawing
    // interleave with the parse. The terminal fills progressively instead of
    // freezing. emulatorAppend itself must stay on the main thread (termux
    // emulator is not thread-safe against rendering), so bounding the pass
    // is the whole fix.

    /** Queue of ByteArray chunks and Runnable actions; guarded by itself. */
    private val pending = ArrayDeque<Any>()

    /** Whether [pump] is posted/running; guarded by [pending]. */
    private var pumpScheduled = false

    private fun enqueueBytes(data: ByteArray) {
        if (data.isEmpty()) return
        synchronized(pending) {
            // Pre-slice giant frames so one queue item never exceeds the
            // budget — the pump processes whole items.
            var off = 0
            while (off < data.size) {
                val end = minOf(off + PUMP_CHUNK, data.size)
                pending.addLast(if (off == 0 && end == data.size) data else data.copyOfRange(off, end))
                off = end
            }
            schedulePumpLocked()
        }
    }

    /** Run [action] on the main thread, ordered after everything queued before it. */
    private fun enqueueAction(action: Runnable) {
        synchronized(pending) {
            pending.addLast(action)
            schedulePumpLocked()
        }
    }

    private fun schedulePumpLocked() {
        if (!pumpScheduled) {
            pumpScheduled = true
            main.post(pump)
        }
    }

    private val pump = object : Runnable {
        override fun run() {
            var budget = PUMP_BUDGET
            while (budget > 0) {
                val item = synchronized(pending) { pending.removeFirstOrNull() } ?: break
                when (item) {
                    is Runnable -> item.run()
                    is ByteArray -> {
                        // emulatorAppendNow, NOT emulatorAppend: the latter
                        // funnels through a bounded (64KB) blocking ByteQueue
                        // whose drain side is this very thread — one pass
                        // whose writes exceed the free space (e.g. the 8-byte
                        // alt-screen preamble plus two full chunks) parked
                        // the main thread in ByteQueue.write forever, the
                        // blank-terminal ANR on heavy sessions. Direct append
                        // has no queue, so nothing to block on; this pump is
                        // already the ordering + batching layer.
                        val behind = staged
                        if (behind != null) behind.append(item, item.size) else emulatorAppendNow(item, item.size)
                        budget -= item.size
                    }
                }
            }
            synchronized(pending) {
                if (pending.isEmpty()) pumpScheduled = false else main.post(this)
            }
        }
    }

    fun ttyPath(): String? = hostTty

    /** The session ended or this client was detached: it won't connect again. */
    val isOver: Boolean get() = sessionOver

    /** A new connection is up: whatever it sends goes into a fresh emulator. */
    private fun stage() {
        val shown = emulator ?: return
        synchronized(pending) { pending.clear() } // the old connection's
        foreignSize = false
        staged = TerminalEmulator(this, lastCols, lastRows, lastCellW, lastCellH, SCROLLBACK_ROWS, mClient)
            .also { it.copyStateFrom(shown) }
        main.removeCallbacks(commitLate)
        main.postDelayed(commitLate, READY_TIMEOUT_MS)
    }

    private fun commit() {
        mEmulator = staged ?: return
        staged = null
        main.removeCallbacks(commitLate)
        onEmulatorReplaced()
    }

    /** The connection is gone. Half a history is worse than the old screen. */
    private fun unstage() {
        if (staged == null) return
        main.removeCallbacks(commitLate)
        synchronized(pending) { pending.clear() }
        staged = null
    }

    /**
     * First data of a connection. Older servers send all the history they
     * have, up to megabytes; cut that to the rows that are kept.
     */
    private fun lastRowsOf(data: ByteArray): ByteArray {
        var left = SCROLLBACK_ROWS + lastRows
        for (i in data.indices.reversed()) {
            if (data[i] == '\n'.code.toByte() && --left == 0) return data.copyOfRange(i + 1, data.size)
        }
        return data
    }

    override fun initializeEmulator(columns: Int, rows: Int, cellWidthPixels: Int, cellHeightPixels: Int) {
        lastCellW = cellWidthPixels
        lastCellH = cellHeightPixels
        super.initializeEmulator(columns, rows, cellWidthPixels, cellHeightPixels)
        connect()
        emulatorReady = true
    }

    override fun updateSize(columns: Int, rows: Int, cellWidthPixels: Int, cellHeightPixels: Int) {
        if (emulator == null) return super.updateSize(columns, rows, cellWidthPixels, cellHeightPixels)
        // Showing the session again attaches a new view, mostly of the same size.
        if (columns == lastCols && rows == lastRows && cellWidthPixels == lastCellW && cellHeightPixels == lastCellH) return
        if (foreignSize) return onSizeChanged(columns, rows, cellWidthPixels, cellHeightPixels)
        staged?.resize(columns, rows, cellWidthPixels, cellHeightPixels)
        super.updateSize(columns, rows, cellWidthPixels, cellHeightPixels)
    }

    override fun onSizeChanged(columns: Int, rows: Int, cellWidthPixels: Int, cellHeightPixels: Int) {
        lastCellW = cellWidthPixels
        lastCellH = cellHeightPixels
        lastCols = columns
        lastRows = rows
        sendResize(columns, rows)
    }

    /**
     * Another client resized the tmux window (issue #80): control-mode output
     * is only correct while the window width equals our grid width, so the
     * relay tells us to match the window. Erase the stale frame first — it
     * can't be correct at the new width and would reflow into wrapped junk —
     * then resize the emulator; the relay follows up with a full repaint of
     * the visible frame. When the window returns to our declared size the
     * relay sends a winsize with our own dimensions and the same path
     * restores. The view clips columns beyond its width until then (the web
     * client scrolls horizontally instead).
     */
    private fun applyWinsize(cols: Int, rows: Int) {
        if (cols <= 0 || rows <= 0) return
        // Through the queue, not main.post: output that arrived BEFORE the
        // winsize must be parsed at the old grid before we erase and resize.
        enqueueAction {
            val target = staged ?: emulator ?: return@enqueueAction
            if (lastCellW <= 0 || lastCellH <= 0) return@enqueueAction
            val clear = "\u001B[2J\u001B[H".toByteArray()
            target.append(clear, clear.size)
            // Not updateSize: this is not OUR size. Declared as ours, the
            // relay would never lift the override.
            target.resize(cols, rows, lastCellW, lastCellH)
            foreignSize = cols != lastCols || rows != lastRows
            notifyScreenUpdate()
        }
    }

    override fun write(data: ByteArray, offset: Int, count: Int) {
        // Skip mTerminalToProcessIOQueue entirely — send straight through the socket.
        val socket = ws ?: return
        var slice = if (offset == 0 && count == data.size) data else data.copyOfRange(offset, offset + count)
        // Strip terminal-report auto-replies the emulator generates when a query
        // reaches it — DA1/DA2 "who are you", DSR status, CPR cursor position
        // (plain and DECXCPR forms). Mirrors reportReplyRegex in
        // web/static/js/terminal.js (#79): no keyboard produces these byte
        // shapes, and forwarding them is the one injection path that's ours —
        // at the tmux end an unexpected reply gets typed into the pane as
        // garbage like "?61;4;...52c". ISO-8859-1 round-trips bytes losslessly.
        if (slice.contains(0x1b.toByte())) {
            val s = String(slice, Charsets.ISO_8859_1)
            val filtered = REPORT_REPLY.replace(s, "")
            if (filtered.length != s.length) {
                if (filtered.isEmpty()) return
                slice = filtered.toByteArray(Charsets.ISO_8859_1)
            }
        }
        socket.send(ByteString.of(*slice))
    }

    override fun finishIfRunning() {
        userClosed = true
        main.removeCallbacks(commitLate)
        reconnectRunnable?.let { main.removeCallbacks(it) }
        reconnectRunnable = null
        ws?.close(1000, "client closed")
        ws = null
    }

    /**
     * Called when the screen turns off / the app is backgrounded. Closes the
     * relay socket cleanly (so the server detaches this client) and cancels any
     * pending reconnect. NOT a user-close — [resume] will reconnect. Nulling
     * [ws] first marks the old socket stale so its onClosed/onFailure are ignored.
     */
    fun pause() {
        if (userClosed) return
        reconnectRunnable?.let { main.removeCallbacks(it) }
        reconnectRunnable = null
        val old = ws
        ws = null
        old?.close(1000, "app backgrounded")
        main.post { if (ws == null) unstage() }
    }

    /**
     * Called when the app returns to the foreground (screen wakes) and when
     * this session's page becomes the visible one in the swipe carousel. The
     * OS tears WebSockets down while backgrounded and the failure often isn't
     * observed until pings resume — leaving the page dead with no reconnect in
     * flight. Reconnecting here makes wake-up recovery immediate, and the
     * page-change call guarantees a swipe never lands on a dead socket waiting
     * out a reconnect backoff. No-op if already connected, user-closed, or
     * before the first connect.
     */
    fun resume() {
        if (userClosed || sessionOver || !emulatorReady || ws != null) return
        reconnectRunnable?.let { main.removeCallbacks(it) }
        reconnectRunnable = null
        retryCount = 0
        connect()
    }

    /**
     * Reconnect with exponential backoff after an unexpected disconnect.
     * Caps at ~30s. Cancelled by finishIfRunning().
     */
    private fun scheduleReconnect() {
        if (userClosed) return
        val attempt = retryCount.coerceAtMost(5)
        val delayMs = (1000L shl attempt).coerceAtMost(30_000L) // 1, 2, 4, 8, 16, 30, 30, …
        retryCount++
        enqueueBytes("\r\n[reconnecting in ${delayMs / 1000}s …]".toByteArray())
        val r = Runnable {
            if (userClosed) return@Runnable
            enqueueBytes("\r\n[reconnecting…]".toByteArray())
            connect()
        }
        reconnectRunnable = r
        main.postDelayed(r, delayMs)
    }

    private fun connect() {
        val base = profile.baseUrl.trimEnd('/')
        val wsUrl = base
            .replaceFirst(Regex("^https://"), "wss://")
            .replaceFirst(Regex("^http://"), "ws://") +
            "/ws/" + encode(hostName) + "/" + encode(sessionName) + "?mouse=off&mode=control&history=$SCROLLBACK_ROWS" +
            // Someone may have ended the session since; attaching would bring
            // it back as an empty shell.
            if (connectedOnce) "&existing=1" else ""

        val req = Request.Builder()
            .url(wsUrl)
            .addHeader("Authorization", "Bearer ${profile.token}")
            .build()

        ws = http.newWebSocket(req, object : WebSocketListener() {
            /** Before the history has arrived. Only used on the socket's thread. */
            private var starting = true

            override fun onOpen(webSocket: WebSocket, response: Response) {
                main.post {
                    if (webSocket !== ws) return@post
                    retryCount = 0
                    connectedOnce = true
                    stage()
                    // After staging: everything that answers it comes later.
                    sendResize(lastCols, lastRows)
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val data = bytes.toByteArray()
                if (!starting || (data.size < 64 && PREAMBLE.matches(String(data, Charsets.ISO_8859_1)))) {
                    return onMain(webSocket) { enqueueBytes(data) }
                }
                starting = false
                val kept = lastRowsOf(data)
                onMain(webSocket) { enqueueBytes(kept); enqueueAction { commit() } }
            }

            override fun onMessage(webSocket: WebSocket, text: String) = onMain(webSocket) { onControl(text) }

            /** In order after [onOpen]'s part, and not from a socket we've replaced. */
            private fun onMain(webSocket: WebSocket, action: () -> Unit) {
                main.post { if (webSocket === ws) action() }
            }

            private fun onControl(text: String) {
                try {
                    val msg = JSONObject(text)
                    when (msg.optString("type")) {
                        "ready" -> enqueueAction { commit() }
                        "tty" -> hostTty = msg.optString("tty").takeIf { it.isNotBlank() }
                        "kicked" -> enqueueBytes("\r\n[detached by another client]".toByteArray())
                        "winsize" -> applyWinsize(msg.optInt("cols"), msg.optInt("rows"))
                        "terminated" -> {
                            val reason = msg.optString("reason").ifBlank { "terminated" }
                            enqueueBytes("\r\n[session $reason]".toByteArray())
                        }
                    }
                } catch (_: Throwable) {
                    // Ignore malformed control frames.
                }
            }

            // Answer the server's close, or it ends as a failure instead of
            // onClosed, and the code that says why is lost.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                main.post {
                    if (webSocket !== ws) return@post // a socket we've already replaced (pause/reconnect)
                    ws = null // dead — lets resume() reconnect immediately instead of early-returning
                    unstage()
                    enqueueBytes("\r\n[connection closed${if (reason.isNotBlank()) " — $reason" else ""}]".toByteArray())
                    // 4000/4001/4002 are deliberate ends (session over, kicked,
                    // killed/offloaded) — reconnecting would new-session -A the
                    // session straight back to life. Only network-shaped
                    // closes are worth retrying.
                    if (code in FINAL_CLOSE_CODES) {
                        sessionOver = true
                    } else if (!userClosed) {
                        scheduleReconnect()
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                main.post {
                    if (webSocket !== ws) return@post // a socket we've already replaced (pause/reconnect)
                    ws = null // dead — lets resume() reconnect immediately instead of early-returning
                    unstage()
                    enqueueBytes("\r\n[connection error: ${t.message ?: t.javaClass.simpleName}]".toByteArray())
                    // 409: it was killed or offloaded a moment ago.
                    if (response?.code == 409) sessionOver = true
                    else if (!userClosed) scheduleReconnect()
                }
            }
        })
    }

    private fun sendResize(cols: Int, rows: Int) {
        if (cols <= 0 || rows <= 0) return
        val socket = ws ?: return
        val payload = JSONObject().apply {
            put("type", "resize")
            put("cols", cols)
            put("rows", rows)
        }.toString()
        socket.send(payload)
    }

    private fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
}
