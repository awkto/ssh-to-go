package io.sshtogo.android.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A tmux session by where it lives. */
data class SessionRef(val host: String, val name: String)

/**
 * The tmux sessions opened during this app run, per server, in first-opened
 * order. The terminal swipes through these rather than through every session
 * on the server, so a swipe never connects to something you didn't open.
 *
 * Not persisted: it is the working set of this run. Backed by snapshot
 * state, so composables that read it follow changes.
 */
class OpenedSessions {
    private var byProfile by mutableStateOf<Map<String, List<SessionRef>>>(emptyMap())

    fun list(profileId: String): List<SessionRef> = byProfile[profileId].orEmpty()

    fun markOpened(profileId: String, ref: SessionRef) {
        if (ref !in list(profileId)) update(profileId) { it + ref }
    }

    /** Drop [ref] from the set. The tmux session itself keeps running. */
    fun close(profileId: String, ref: SessionRef) = update(profileId) { it - ref }

    /** Keep a renamed session's place in the order. */
    fun rename(profileId: String, from: SessionRef, to: SessionRef) =
        update(profileId) { l -> l.map { if (it == from) to else it }.distinct() }

    private fun update(profileId: String, change: (List<SessionRef>) -> List<SessionRef>) {
        byProfile = byProfile + (profileId to change(list(profileId)))
    }
}
