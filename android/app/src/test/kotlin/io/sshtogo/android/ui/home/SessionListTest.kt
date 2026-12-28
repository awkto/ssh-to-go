package io.sshtogo.android.ui.home

import io.sshtogo.android.data.SessionGrouping
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.data.SessionSort
import io.sshtogo.android.net.HostConfig
import io.sshtogo.android.net.HostSessionEntry
import io.sshtogo.android.net.HostState
import io.sshtogo.android.net.MissingSession
import io.sshtogo.android.net.TmuxSession
import io.sshtogo.android.ui.icons.SessionIcon
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionListTest {
    private fun item(
        name: String, host: String = "pro", group: SessionGroup = SessionGroup.IDLE,
        activity: Long = 0, created: Long = 0, opened: Long = 0,
        starred: Boolean = false, tags: List<String> = emptyList(),
    ) = SessionItem(SessionRef(host, name), group, activity, activity, created, opened, starred = starred, tags = tags)

    private fun names(items: List<SessionItem>, sort: SessionSort) =
        groupSessions(items, sort, SessionGrouping.STATUS).flatMap { it.items }.map { it.ref.name }

    @Test fun defaultHostRule() {
        val hosts = listOf("neotc", "pro", "nas")
        val items = listOf(item("old", "pro", created = 1), item("new", "nas", created = 2))
        assertEquals("neotc", pickHost(hosts, "neotc", "pro", "nas", items))
        assertEquals("pro", pickHost(hosts, null, "pro", "nas", items))
        assertEquals("neotc", pickHost(hosts, null, "", "neotc", items))
        assertEquals("nas", pickHost(hosts, null, "", "", items))
        assertEquals("neotc", pickHost(hosts, null, "gone", "neotc", items))
        assertEquals("neotc", pickHost(hosts, null, "gone", "also-gone", emptyList()))
        assertEquals("", pickHost(emptyList(), null, "", "", emptyList()))
    }

    @Test fun parsesServerData() {
        val live = listOf(
            HostSessionEntry("pro", TmuxSession(
                "api", created = "2026-12-20T10:00:00Z", activity = "2026-12-22T10:00:00+10:00",
                lastOutput = "2026-12-22T01:00:00Z", state = "waiting", app = "claude", attachedClients = 2)),
            HostSessionEntry("pro", TmuxSession(
                "old", created = "2026-12-20T10:00:00Z", lastOutput = "0001-01-01T00:00:00Z")),
        )
        val hosts = listOf(HostState(HostConfig("pro", icon = "server", iconColor = "teal"),
            missingSessions = listOf(MissingSession("pro", "parked", command = "/usr/bin/codex --yolo"))))
        val icon = Json.parseToJsonElement("""{"starred":true,"tags":["work"],"icon":"x"}""").jsonObject
        val (api, old, parked) = sessionItems(live, hosts, mapOf("pro:api" to icon, "pro:parked" to icon))
        assertEquals(SessionGroup.NEEDS_YOU, api.group)
        assertTrue(api.starred)
        assertEquals(listOf("work"), api.tags)
        assertEquals(listOf("claude", "", "codex"), listOf(api.app, old.app, parked.app))
        assertEquals(SessionIcon("x", ""), api.icon)
        assertEquals("no entry: the host's icon", SessionIcon("server", "teal"), old.icon)
        assertEquals("needs you 2m", api.statusText(api.sinceMs + 125_000))
        assertEquals(SessionGroup.IDLE, old.group)
        assertEquals("year-1 last_output falls back to created", old.createdMs, old.sinceMs)
        assertEquals(SessionGroup.OFFLOADED, parked.group)
        assertTrue(parked.starred)
        assertEquals("offloaded", parked.statusText(0))
    }

    @Test fun sortsWithinGroupsFavouritesFirst() {
        val items = listOf(
            item("b", activity = 3, created = 1, opened = 2, tags = listOf("work")),
            item("a", activity = 1, created = 3, opened = 1),
            item("c", activity = 2, created = 2, opened = 3, tags = listOf("home")),
        )
        assertEquals(listOf("b", "c", "a"), names(items, SessionSort.ACTIVITY))
        assertEquals(listOf("c", "b", "a"), names(items, SessionSort.OPENED))
        assertEquals(listOf("a", "c", "b"), names(items, SessionSort.CREATED))
        assertEquals(listOf("a", "b", "c"), names(items, SessionSort.NAME))
        assertEquals(listOf("c", "b", "a"), names(items, SessionSort.TAG))
        val mixed = items + item("z", starred = true) + item("w", group = SessionGroup.NEEDS_YOU)
        assertEquals(listOf("w", "z", "b", "c", "a"), names(mixed, SessionSort.ACTIVITY))
    }

    @Test fun favouritesOnTop() {
        val items = listOf(
            item("busy", activity = 9, group = SessionGroup.NEEDS_YOU),
            item("main", activity = 1, starred = true),
            item("ask", activity = 2, starred = true, group = SessionGroup.NEEDS_YOU),
            item("quiet", activity = 3),
            item("parked", activity = 4, group = SessionGroup.OFFLOADED),
            item("parked-fav", starred = true, group = SessionGroup.OFFLOADED),
        )
        fun sections(items: List<SessionItem>) =
            groupSessions(items, SessionSort.ACTIVITY, SessionGrouping.FAVOURITES).map { s -> s.title to s.items.map { it.ref.name } }
        assertEquals(listOf(
            "Favourites" to listOf("ask", "main"),
            "Other sessions" to listOf("busy", "quiet"),
            "Offloaded" to listOf("parked-fav", "parked"),
        ), sections(items))
        assertEquals(listOf("Sessions" to listOf("busy", "quiet")), sections(items.filter { !it.starred && !it.offloaded }))
        assertEquals(emptyList<Any>(), sections(emptyList()))
    }

    @Test fun filtersAndSearch() {
        val s = item("Api-Refactor", "build-01", SessionGroup.WORKING, tags = listOf("work"))
        assertTrue(s.matches(FILTER_ALL) && s.matches(FILTER_WORKING) && s.matches("work"))
        assertFalse(s.matches(FILTER_STARRED) || s.matches(FILTER_UNTAGGED) || s.matches("home"))
        assertTrue(s.matchesQuery("") && s.matchesQuery("api") && s.matchesQuery("BUILD wor"))
        assertFalse(s.matchesQuery("api nas"))
    }

    @Test fun ages() {
        assertEquals(listOf("0s", "59s", "1m", "2h", "3d"),
            listOf(-5L, 59_000, 60_000, 7_300_000, 3 * 86_400_000L).map(::shortAge))
    }

    @Test fun dangerousModeEditsOnlyTheFlag() {
        for (a in Agent.entries) {
            assertEquals(a, Agent.of(a.command))
            assertFalse(a.isDangerous(a.command))
            val on = a.setDangerous(a.command, true)
            assertTrue(on, a.isDangerous(on))
            assertEquals("no double flag", on, a.setDangerous(on, true))
            assertEquals(a.command, a.setDangerous(on, false))
        }
        assertEquals("claude --dangerously-skip-permissions --name \$name",
            Agent.CLAUDE.setDangerous("claude --name \$name", true))
        assertTrue(Agent.CODEX.isDangerous("codex --yolo"))
        assertEquals("codex", Agent.CODEX.setDangerous("codex --yolo", false))
        assertFalse(Agent.OPENCODE.isDangerous("opencode --autosave"))
        assertEquals(null, Agent.of("htop"))
        assertEquals(null, Agent.of(""))
    }
}
