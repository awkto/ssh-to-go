package io.sshtogo.android.terminal

import android.os.Handler
import android.os.Looper
import io.sshtogo.android.data.ServerProfile
import io.sshtogo.android.data.SessionRef

/** One open terminal. It outlives the views that show it. */
internal class SessionHolder(val profile: ServerProfile, val ref: SessionRef) {
    val client = ViewBackedSessionClient()
    val session = RelayTerminalSession(profile, ref.host, ref.name, client) { client.view?.onEmulatorReplaced() }

    /** Rows scrolled up when last shown, as a negative number. */
    var topRow = 0
}

/**
 * The terminals of recently opened sessions, for as long as the app runs, so
 * that going back to one shows it at once.
 *
 *  - The [LIVE] last shown stay connected and keep receiving output.
 *  - Up to [KEPT] keep their text. Showing one of the others reconnects
 *    behind its last screen.
 *  - In the background, and a while after leaving the terminal screen, all
 *    are disconnected and the text stays. A connection counts as a tmux
 *    client: it affects the window size and keeps a throwaway session alive.
 *
 * The text of one takes 1 to 3 MB at usual widths (2000 rows of about 12
 * bytes per column). Main thread only.
 */
class TerminalPool {
    /** Least recently shown first. */
    private val holders = LinkedHashMap<Pair<String, SessionRef>, SessionHolder>(16, 0.75f, true)
    private val main = Handler(Looper.getMainLooper())
    private val pauseAll = Runnable { holders.values.forEach { it.session.pause() } }

    internal fun get(profile: ServerProfile, ref: SessionRef): SessionHolder {
        val key = profile.id to ref
        holders[key]?.let { if (it.profile == profile) return it else close(profile.id, ref) }
        return SessionHolder(profile, ref).also { holders[key] = it; trim() }
    }

    /** [get] without creating it or counting as use. */
    internal fun peek(profileId: String, ref: SessionRef): SessionHolder? =
        holders.entries.firstOrNull { it.key == profileId to ref }?.value

    /** [ref] is on screen now: connect it if it isn't. */
    fun shown(profile: ServerProfile, ref: SessionRef) {
        main.removeCallbacks(pauseAll)
        get(profile, ref).session.resume()
        trim()
    }

    /** Opened from the session list: an ended one starts over instead of showing its end. */
    fun open(profile: ServerProfile, ref: SessionRef) {
        if (peek(profile.id, ref)?.session?.isOver == true) close(profile.id, ref)
    }

    fun close(profileId: String, ref: SessionRef) {
        holders.remove(profileId to ref)?.session?.finishIfRunning()
    }

    /** The server was removed from the app. */
    fun closeAll(profileId: String) =
        holders.keys.filter { it.first == profileId }.forEach { close(it.first, it.second) }

    /** The terminal screen is gone. */
    fun onLeft() {
        main.removeCallbacks(pauseAll)
        main.postDelayed(pauseAll, IDLE_MS)
    }

    fun onBackground() = pauseAll.run()

    /** Back from the background with a terminal showing: reconnect it and the others that were live. */
    fun onForeground() {
        if (holders.values.any { it.client.view != null }) newestFirst().take(LIVE).forEach { it.session.resume() }
    }

    /** Memory is short: keep only the terminals that can be live. */
    fun onTrimMemory() = trim(kept = LIVE)

    private fun newestFirst() = holders.values.toList().asReversed()

    private fun trim(kept: Int = KEPT) {
        newestFirst().filter { it.client.view == null }.let { hidden ->
            val shown = holders.size - hidden.size
            hidden.drop((LIVE - shown).coerceAtLeast(0)).forEach { it.session.pause() }
            hidden.drop((kept - shown).coerceAtLeast(0)).forEach { close(it.profile.id, it.ref) }
        }
    }

    private companion object {
        const val LIVE = 5
        const val KEPT = 10
        const val IDLE_MS = 2 * 60_000L
    }
}
