package io.sshtogo.android.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
data class MeResponse(
    val authenticated: Boolean,
    @SerialName("no_auth") val noAuth: Boolean = false,
    val version: String = "",
)

/**
 * Subset of the ssh-to-go HTTP API that the Android app calls. Mirrors the routes in
 * internal/api/router.go.
 *
 * Authentication is via a bearer API token created in the web UI under
 * Settings → API tokens. The app pastes the token into the Add Server screen and
 * validates it by calling /api/me before persisting the profile.
 */
interface SshToGoApi {
    @GET("api/me")
    suspend fun me(): MeResponse

    @GET("api/hosts")
    suspend fun hosts(): List<HostState>

    @GET("api/sessions")
    suspend fun sessions(): List<HostSessionEntry>

    // Create a new tmux session on a host. Mirrors the web UI's
    // POST /api/hosts/{host}/sessions. The server sanitizes the name
    // (spaces -> hyphens), expands $name/$date in cwd and command
    // server-side, and returns 409 if the name already exists (live or
    // offloaded). The response carries the sanitized name — open the
    // terminal with THAT, not the typed name.
    @POST("api/hosts/{host}/sessions")
    suspend fun createSession(
        @Path("host") host: String,
        @Body req: CreateSessionRequest,
    ): CreateSessionResponse

    // Bring an offloaded session back: the server recreates it in the
    // directory and with the launch command it recorded. 409 if it is
    // already live, 404 if it is no longer tracked. The response carries
    // the sanitized name it now runs under — open the terminal with that.
    @POST("api/hosts/{host}/sessions/{session}/recreate")
    suspend fun recreateSession(
        @Path("host") host: String,
        @Path("session") session: String,
    ): RecreateSessionResponse

    // Commands sessions were started with, most recent first (server-side
    // list, shared with the web New Session form's chips; capped at 20).
    @GET("api/recent-commands")
    suspend fun recentCommands(): List<RecentCommand>

    // Kill a session. Also forgets it, so it can't be resumed.
    @DELETE("api/hosts/{host}/sessions/{session}")
    suspend fun killSession(@Path("host") host: String, @Path("session") session: String)

    // Stop a session but remember its directory and command for recreateSession.
    @POST("api/hosts/{host}/sessions/{session}/offload")
    suspend fun offloadSession(@Path("host") host: String, @Path("session") session: String)

    // Drop an offloaded session's record.
    @POST("api/hosts/{host}/sessions/{session}/forget")
    suspend fun forgetSession(@Path("host") host: String, @Path("session") session: String)

    // new_name comes back sanitized; 409 if it is taken.
    @PUT("api/hosts/{host}/sessions/{session}")
    suspend fun renameSession(
        @Path("host") host: String,
        @Path("session") session: String,
        @Body req: RenameSessionRequest,
    ): RenameSessionResponse

    @POST("api/hosts/{host}/sessions/{session}/duplicate")
    suspend fun duplicateSession(
        @Path("host") host: String,
        @Path("session") session: String,
    ): CreateSessionResponse

    // The ssh command that attaches to the session from any terminal.
    @GET("api/hosts/{host}/sessions/{session}/handoff")
    suspend fun handoff(@Path("host") host: String, @Path("session") session: String): HandoffResponse

    // Detach every client except excludeTty (ours, when a terminal is open).
    @POST("api/hosts/{host}/sessions/{session}/detach-clients")
    suspend fun detachClients(
        @Path("host") host: String,
        @Path("session") session: String,
        @Body req: DetachClientsRequest,
    ): DetachClientsResponse

    // The last lines each named session is showing, as plain text. Needs
    // server v1.43; sessions that no longer exist are left out.
    @GET("api/hosts/{host}/screens")
    suspend fun screens(
        @Path("host") host: String,
        @Query("session") sessions: List<String>,
        @Query("lines") lines: Int,
    ): ScreensResponse

    @POST("api/hosts")
    suspend fun addHost(@Body req: HostRequest)

    // Replaces every field except the name, so send back what isn't edited.
    @PUT("api/hosts/{host}")
    suspend fun updateHost(@Path("host") host: String, @Body req: HostRequest)

    @DELETE("api/hosts/{host}")
    suspend fun deleteHost(@Path("host") host: String)

    // Poll one host now instead of waiting for the next round.
    @POST("api/hosts/{host}/scan")
    suspend fun scanHost(@Path("host") host: String)

    // Server settings as raw JSON: the PUT replaces all of them, so a change
    // sends back every field, including ones the app doesn't know.
    @GET("api/settings")
    suspend fun settings(): JsonObject

    @PUT("api/settings")
    suspend fun updateSettings(@Body settings: JsonObject): JsonObject

    // Per-session preferences keyed "host:session" (icon, colour, star,
    // theme, keep_awake, last_accessed, tags). Kept as raw JSON objects so
    // a save can send back every field, including ones the app doesn't
    // model — the PUT replaces the whole entry.
    @GET("api/session-icons")
    suspend fun sessionIcons(): Map<String, JsonObject>

    @PUT("api/session-icons/{host}/{session}")
    suspend fun setSessionIcon(
        @Path("host") host: String,
        @Path("session") session: String,
        @Body entry: JsonObject,
    ): Map<String, String>

    // Tag -> OKLCH hue (0-359). The server gives a tag a random palette hue
    // the first time a session carries it.
    @GET("api/tag-colors")
    suspend fun tagColors(): Map<String, Int>

    @PUT("api/tag-colors/{tag}")
    suspend fun setTagColor(
        @Path("tag") tag: String,
        @Body req: TagColorRequest,
    ): Map<String, String>
}

@Serializable
data class TagColorRequest(val hue: Int)

@Serializable
data class RenameSessionRequest(@SerialName("new_name") val newName: String)

@Serializable
data class RenameSessionResponse(@SerialName("new_name") val newName: String = "")

@Serializable
data class HandoffResponse(val command: String = "")

@Serializable
data class DetachClientsRequest(@SerialName("exclude_tty") val excludeTty: String)

@Serializable
data class DetachClientsResponse(val detached: Int = 0)

@Serializable
data class ScreensResponse(val screens: Map<String, String>)

@Serializable
data class HostRequest(
    val name: String,
    val address: String,
    val port: Int,
    val user: String,
    @SerialName("key_name") val keyName: String,
    val os: String,
    val icon: String,
    @SerialName("icon_color") val iconColor: String,
)

// ──────────────────────────────────────────────────────────────────────────────
// Wire format mirrors the Go shapes in internal/hub/hub.go and the
// hostResponse wrapper in internal/api/handlers.go (which embeds HostState
// and adds missing_sessions).
// ──────────────────────────────────────────────────────────────────────────────

@Serializable
data class HostConfig(
    val name: String,
    val address: String = "",
    val port: Int = 22,
    val user: String = "",
    @SerialName("key_name") val keyName: String = "",
    val os: String = "",
    val icon: String = "",
    @SerialName("icon_color") val iconColor: String = "",
)

@Serializable
data class HostMetrics(
    val cpu: Double = 0.0,
    val mem: Double = 0.0,
    val disk: Double = 0.0,
    val load1: Double = 0.0,
)

@Serializable
data class HostState(
    val config: HostConfig,
    @SerialName("tmux_detected") val tmuxDetected: Boolean = false,
    @SerialName("tmux_version") val tmuxVersion: String = "",
    val sessions: List<TmuxSession>? = null,
    @SerialName("last_poll") val lastPoll: String = "",
    val error: String = "",
    val online: Boolean = false,
    @SerialName("detected_os") val detectedOs: String = "",
    val metrics: HostMetrics? = null,
    @SerialName("missing_sessions") val missingSessions: List<MissingSession> = emptyList(),
) {
    // Flat conveniences so UI code doesn't have to know the wire shape.
    val name: String get() = config.name
    val address: String get() = config.address
    val user: String get() = config.user
    val os: String get() = detectedOs.ifBlank { config.os }
}

@Serializable
data class TmuxSession(
    val name: String,
    val windows: Int = 1,
    val created: String = "",
    // Last user/program activity in the session (RFC3339), emitted by the
    // server from tmux's #{session_activity}. Drives "most recently used"
    // sorting, mirroring the desktop UI. Falls back to created when absent.
    val activity: String = "",
    val attached: Boolean = false,
    @SerialName("attached_clients") val attachedClients: Int = 0,
    // When a pane last printed something, and working / waiting / idle.
    // Both empty when the server or host doesn't report them.
    @SerialName("last_output") val lastOutput: String = "",
    val state: String = "",
    /** Program in the foreground, such as "claude" or "bash". From server v1.45. */
    val app: String = "",
)

@Serializable
data class CreateSessionRequest(
    val name: String,
    val cwd: String = "",
    // Create the working directory on the host if it doesn't exist yet.
    @SerialName("create_dir") val createDir: Boolean = false,
    // Launch command typed into the fresh session (send-keys after the
    // shell prompt appears). Empty = plain shell.
    val command: String = "",
    // Throwaway sessions are killed by the server sweeper after sitting
    // idle with no client attached.
    val throwaway: Boolean = false,
    // Incognito sessions are hidden from listings and never recorded in
    // the recent-commands chips.
    val incognito: Boolean = false,
)

@Serializable
data class CreateSessionResponse(
    val status: String = "",
    // The sanitized name tmux really uses (typed "my session" becomes
    // "my-session") — the name to open the terminal with.
    val name: String = "",
)

@Serializable
data class RecreateSessionResponse(
    val name: String = "",
    @SerialName("working_dir") val workingDir: String = "",
    val command: String = "",
)

@Serializable
data class RecentCommand(
    val command: String,
    @SerialName("last_used") val lastUsed: String = "",
    val count: Int = 0,
)

@Serializable
data class MissingSession(
    val host: String,
    val name: String,
    @SerialName("working_dir") val workingDir: String = "",
    val command: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("last_seen_at") val lastSeenAt: String = "",
    @SerialName("auto_offloaded") val autoOffloaded: Boolean = false,
) {
    // Epoch millis the poller last saw it running; 0 if unknown.
    val lastSeenEpochMs: Long get() = parseEpochMs(lastSeenAt)
}

// /api/sessions returns a flat list keyed by host_name.
@Serializable
data class HostSessionEntry(
    @SerialName("host_name") val hostName: String,
    val session: TmuxSession,
)

/**
 * Parse an RFC3339 timestamp to epoch millis, or 0 if blank/unparseable.
 * Uses OffsetDateTime, not Instant.parse: the Go server emits the zone-offset
 * form ("...+10:00") for non-UTC hosts, which Instant.parse rejects — that
 * would silently zero every timestamp and disable the most-recently-used sort.
 * Go's zero time (year 1) also counts as unknown.
 */
fun parseEpochMs(s: String): Long =
    if (s.isBlank()) 0L
    else runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        .getOrDefault(0L).coerceAtLeast(0L)
