package io.sshtogo.android.ui.home

import io.sshtogo.android.data.SessionGrouping
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.data.SessionSort
import io.sshtogo.android.net.HostSessionEntry
import io.sshtogo.android.net.HostState
import io.sshtogo.android.net.parseEpochMs
import io.sshtogo.android.ui.icons.SessionIcon
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** What the session list shows and in which order. Plain functions, so they are unit tested. */

enum class SessionGroup(val label: String) {
    NEEDS_YOU("Needs you"),
    WORKING("Working"),
    IDLE("Idle"),
    OFFLOADED("Offloaded"),
}

data class SessionItem(
    val ref: SessionRef,
    val group: SessionGroup,
    /** When it entered the state shown: last output, or last seen if offloaded. 0 = unknown. */
    val sinceMs: Long,
    val activityMs: Long,
    val createdMs: Long,
    val openedMs: Long,
    val clients: Int = 0,
    val starred: Boolean = false,
    val keepAwake: Boolean = false,
    val tags: List<String> = emptyList(),
    val workingDir: String = "",
    val command: String = "",
    val icon: SessionIcon = SessionIcon(),
    /** The running program, or for an offloaded session the one it starts with. */
    val app: String = "",
) {
    val offloaded: Boolean get() = group == SessionGroup.OFFLOADED
}

// Filters other than a tag. A tag never starts with ':'.
const val FILTER_ALL = ""
const val FILTER_NEEDS_YOU = ":needs-you"
const val FILTER_WORKING = ":working"
const val FILTER_STARRED = ":starred"
const val FILTER_OFFLOADED = ":offloaded"
const val FILTER_UNTAGGED = ":untagged"

/** Key of a session's entry in /api/session-icons. */
fun iconKey(ref: SessionRef) = "${ref.host}:${ref.name}"

fun JsonObject.flag(name: String): Boolean =
    runCatching { this[name]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false

fun JsonObject.text(name: String): String =
    runCatching { this[name]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()

fun JsonObject.tags(): List<String> =
    runCatching { this["tags"]?.jsonArray?.map { it.jsonPrimitive.content } }.getOrNull().orEmpty()

fun sessionItems(
    live: List<HostSessionEntry>,
    hosts: List<HostState>,
    icons: Map<String, JsonObject>,
): List<SessionItem> {
    fun SessionItem.withIcon(): SessionItem {
        val icon = icons[iconKey(ref)]
            // Like the web: a session without an entry shows its host's icon.
            ?: return copy(icon = hosts.firstOrNull { it.name == ref.host }?.config
                ?.let { SessionIcon(it.icon, it.iconColor) } ?: SessionIcon())
        return copy(
            icon = SessionIcon(icon.text("icon"), icon.text("color")),
            starred = icon.flag("starred"),
            keepAwake = icon.flag("keep_awake"),
            tags = icon.tags(),
            openedMs = parseEpochMs(icon.text("last_accessed")),
        )
    }
    val running = live.map { (host, s) ->
        val created = parseEpochMs(s.created)
        val activity = maxOf(parseEpochMs(s.activity), created)
        SessionItem(
            ref = SessionRef(host, s.name),
            group = when (s.state) {
                "waiting" -> SessionGroup.NEEDS_YOU
                "working" -> SessionGroup.WORKING
                else -> SessionGroup.IDLE
            },
            sinceMs = parseEpochMs(s.lastOutput).takeIf { it > 0 } ?: activity,
            // Not lastOutput: busy sessions print all the time and would keep
            // swapping places in the list.
            activityMs = activity,
            createdMs = created,
            openedMs = 0,
            clients = s.attachedClients,
            app = s.app,
        ).withIcon()
    }
    val offloaded = hosts.flatMap { h -> h.missingSessions.map { h.name to it } }.map { (host, m) ->
        SessionItem(
            ref = SessionRef(host, m.name),
            group = SessionGroup.OFFLOADED,
            sinceMs = m.lastSeenEpochMs,
            activityMs = m.lastSeenEpochMs,
            createdMs = parseEpochMs(m.createdAt),
            openedMs = 0,
            workingDir = m.workingDir,
            command = m.command,
            app = m.command.trim().substringBefore(' ').substringAfterLast('/'),
        ).withIcon()
    }
    return running + offloaded
}

fun SessionItem.matches(filter: String): Boolean = when (filter) {
    FILTER_ALL -> true
    FILTER_NEEDS_YOU -> group == SessionGroup.NEEDS_YOU
    FILTER_WORKING -> group == SessionGroup.WORKING
    FILTER_STARRED -> starred
    FILTER_OFFLOADED -> offloaded
    FILTER_UNTAGGED -> tags.isEmpty()
    else -> filter in tags
}

/** Every word has to appear in the name, the host or a tag. */
fun SessionItem.matchesQuery(query: String): Boolean =
    query.lowercase().split(' ').filter { it.isNotEmpty() }.all { word ->
        word in ref.name.lowercase() || word in ref.host.lowercase() || tags.any { word in it }
    }

/** A titled part of the list. [group] is set when it holds one status only. */
data class SessionSection(val title: String, val items: List<SessionItem>, val group: SessionGroup? = null)

/**
 * The list's sections in display order, favourites first in each, then by
 * [sort]. Empty sections are left out. Offloaded sessions are always last,
 * favourites too: they aren't running.
 */
fun groupSessions(items: List<SessionItem>, sort: SessionSort, grouping: SessionGrouping): List<SessionSection> {
    val byName = compareBy<SessionItem>({ it.ref.name.lowercase() }, { it.ref.host })
    val order: Comparator<SessionItem> = when (sort) {
        SessionSort.ACTIVITY -> compareByDescending<SessionItem> { it.activityMs }.then(byName)
        SessionSort.OPENED -> compareByDescending<SessionItem> { it.openedMs }.then(byName)
        SessionSort.CREATED -> compareByDescending<SessionItem> { it.createdMs }.then(byName)
        SessionSort.NAME -> byName
        SessionSort.TAG -> compareBy<SessionItem> { it.tags.isEmpty() }
            .thenBy { it.tags.firstOrNull().orEmpty() }.then(byName)
    }
    val sorted = items.sortedWith(compareByDescending<SessionItem> { it.starred }.then(order))
    val sections = when (grouping) {
        SessionGrouping.STATUS -> SessionGroup.entries.map { g -> SessionSection(g.label, sorted.filter { it.group == g }, g) }
        SessionGrouping.FAVOURITES -> {
            val (offloaded, live) = sorted.partition { it.offloaded }
            val (favourites, others) = live.partition { it.starred }
            listOf(
                SessionSection("Favourites", favourites),
                SessionSection(if (favourites.isEmpty()) "Sessions" else "Other sessions", others),
                SessionSection(SessionGroup.OFFLOADED.label, offloaded, SessionGroup.OFFLOADED),
            )
        }
    }
    return sections.filter { it.items.isNotEmpty() }
}

/** "needs you 2m", "working", "idle 3h", "offloaded 5d". */
fun SessionItem.statusText(nowMs: Long): String {
    val word = when (group) {
        SessionGroup.NEEDS_YOU -> "needs you"
        SessionGroup.WORKING -> return "working"
        SessionGroup.IDLE -> "idle"
        SessionGroup.OFFLOADED -> "offloaded"
    }
    return if (sinceMs <= 0) word else "$word ${shortAge(nowMs - sinceMs)}"
}

fun shortAge(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m"
        s < 86400 -> "${s / 3600}h"
        else -> "${s / 86400}d"
    }
}

/**
 * Which host a new session starts on: the one whose button was tapped, else
 * the server's default host, else the host last used from this app, else the
 * host of the newest session. Names that no longer match a host are skipped.
 * Same rule as nsPickHost in the web form.
 */
fun pickHost(
    hosts: List<String>,
    requested: String?,
    default: String,
    lastUsed: String,
    items: List<SessionItem>,
): String {
    val newest = items.filterNot { it.offloaded }.maxByOrNull { it.createdMs }?.ref?.host
    return listOf(requested, default, lastUsed, newest).firstOrNull { it in hosts } ?: hosts.firstOrNull().orEmpty()
}
