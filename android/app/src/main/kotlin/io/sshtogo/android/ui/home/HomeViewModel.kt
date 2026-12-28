package io.sshtogo.android.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.ServerProfile
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.net.CreateSessionRequest
import io.sshtogo.android.net.DetachClientsRequest
import io.sshtogo.android.net.HostRequest
import io.sshtogo.android.net.HostSessionEntry
import io.sshtogo.android.net.HostState
import io.sshtogo.android.net.RenameSessionRequest
import io.sshtogo.android.net.SshToGoClient
import io.sshtogo.android.net.TagColorRequest
import io.sshtogo.android.ui.icons.SessionIcon
import io.sshtogo.android.ui.tags.normalizeTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class HomeState(
    val loaded: Boolean = false,
    /** Why the last refresh failed; the lists below then show older data. */
    val error: String? = null,
    val hosts: List<HostState> = emptyList(),
    val live: List<HostSessionEntry> = emptyList(),
    val icons: Map<String, JsonObject> = emptyMap(),
    val tagColors: Map<String, Int> = emptyMap(),
    val recentCommands: List<String> = emptyList(),
    val settings: JsonObject = JsonObject(emptyMap()),
) {
    val items: List<SessionItem> = sessionItems(live, hosts, icons)
    val allTags: List<String> = items.flatMap { it.tags }.distinct().sorted()
    val defaultHost: String get() = settings.text("default_host")
}

/** Last lines of each session's screen, for the thumbnails. */
data class Screens(
    val text: Map<SessionRef, String> = emptyMap(),
    /** The server predates /api/hosts/{host}/screens. */
    val unsupported: Boolean = false,
)

private const val POLL_MS = 5_000L

/** Settings and recent commands change rarely; fetch them every Nth poll. */
private const val SLOW_EVERY = 12

/**
 * One server's sessions, hosts and settings. Shared by the home tabs and
 * the terminal (see [homeViewModel]), so both show the same state.
 */
class HomeViewModel(val profile: ServerProfile) : ViewModel() {
    private val api = SshToGoClient.forProfile(profile)

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    private val _screens = MutableStateFlow(Screens())
    val screens: StateFlow<Screens> = _screens.asStateFlow()

    private var refreshJob: Job? = null
    private var polls = 0

    // Icon entries are read, changed and written back whole, so two quick
    // taps must not interleave. The counter lets a refresh that overlapped a
    // write keep the newer local copy instead of flashing the old value.
    private val iconLock = Mutex()
    private var iconWrites = 0
    private var iconWritesPending = 0

    /** Fetch everything the lists show. [force] restarts a fetch already under way. */
    fun refresh(force: Boolean = true): Job {
        refreshJob?.let { if (it.isActive) { if (force) it.cancel() else return it } }
        val job = viewModelScope.launch {
            val slow = !_state.value.loaded || polls++ % SLOW_EVERY == 0
            val writesBefore = iconWrites
            try {
                coroutineScope {
                    val hosts = async { api.hosts() }
                    val live = async { api.sessions() }
                    val icons = async { optional { api.sessionIcons() } }
                    val colors = async { optional { api.tagColors() } }
                    val settings = async { if (slow) optional { api.settings() } else null }
                    val recents = async { if (slow) optional { api.recentCommands().map { it.command } } else null }
                    val h = hosts.await(); val l = live.await(); val i = icons.await()
                    val c = colors.await(); val s = settings.await(); val r = recents.await()
                    val iconsStale = iconWritesPending > 0 || iconWrites != writesBefore
                    _state.update {
                        it.copy(
                            loaded = true, error = null, hosts = h, live = l,
                            icons = if (iconsStale) it.icons else i ?: it.icons,
                            tagColors = c ?: it.tagColors,
                            settings = s ?: it.settings,
                            recentCommands = r ?: it.recentCommands,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = SshToGoClient.errorMessage(e)) }
            }
        }
        refreshJob = job
        return job
    }

    /** Nice-to-have data: an older server without the endpoint must not fail the whole list. */
    private suspend fun <T> optional(call: suspend () -> T): T? =
        try { call() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    suspend fun poll() {
        while (true) {
            refresh(force = false).join()
            delay(POLL_MS)
        }
    }

    /** Refresh the screens of [refs], one request per host. */
    suspend fun loadScreens(refs: List<SessionRef>) = coroutineScope {
        refs.groupBy { it.host }.map { (host, list) ->
            async {
                try {
                    val got = api.screens(host, list.map { it.name }, TILE_LINES).screens
                    _screens.update { s ->
                        Screens(s.text + got.map { (name, text) -> SessionRef(host, name) to text })
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // An older server answers with 404 or with the web app's HTML.
                    val old = (e as? retrofit2.HttpException)?.code() == 404 ||
                        e is kotlinx.serialization.SerializationException
                    if (old) _screens.update { it.copy(unsupported = true) }
                }
            }
        }.forEach { it.await() }
    }

    /**
     * Run a server call and refresh. [onDone] gets the result, or null and
     * the reason it failed. [changes] is the host whose sessions it changed:
     * the server is asked to look at that host again first, because its own
     * list is only as fresh as its last poll.
     */
    private fun <T : Any> call(onDone: (T?, String?) -> Unit, changes: String? = null, block: suspend () -> T) {
        viewModelScope.launch {
            try {
                val result = block()
                onDone(result, null)
                if (changes != null) optional { api.scanHost(changes) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onDone(null, SshToGoClient.errorMessage(e))
            }
            refresh()
        }
    }

    fun createSession(host: String, req: CreateSessionRequest, onDone: (String?, String?) -> Unit) = call(onDone, host) {
        api.createSession(host, req).name.ifBlank { req.name }.also {
            SshToGoApplication.instance.prefs.setLastHost(profile.id, host)
            polls = 0 // the command just became a recent one
        }
    }

    fun resume(ref: SessionRef, onDone: (String?, String?) -> Unit) = call(onDone, ref.host) {
        api.recreateSession(ref.host, ref.name).name.ifBlank { ref.name }
    }

    fun rename(ref: SessionRef, newName: String, onDone: (String?, String?) -> Unit) = call(onDone, ref.host) {
        api.renameSession(ref.host, ref.name, RenameSessionRequest(newName)).newName.ifBlank { newName }
    }

    fun duplicate(ref: SessionRef, onDone: (String?, String?) -> Unit) = call(onDone, ref.host) {
        api.duplicateSession(ref.host, ref.name).name
    }

    fun sshCommand(ref: SessionRef, onDone: (String?, String?) -> Unit) = call(onDone) {
        api.handoff(ref.host, ref.name).command
    }

    fun detachOthers(ref: SessionRef, ownTty: String, onDone: (Int?, String?) -> Unit) = call(onDone) {
        api.detachClients(ref.host, ref.name, DetachClientsRequest(ownTty)).detached
    }

    fun offload(ref: SessionRef, onDone: (Unit?, String?) -> Unit) = call(onDone, ref.host) { api.offloadSession(ref.host, ref.name) }

    fun kill(ref: SessionRef, onDone: (Unit?, String?) -> Unit) = call(onDone, ref.host) { api.killSession(ref.host, ref.name) }

    fun forget(ref: SessionRef, onDone: (Unit?, String?) -> Unit) = call(onDone, ref.host) { api.forgetSession(ref.host, ref.name) }

    fun saveHost(existing: Boolean, req: HostRequest, onDone: (Unit?, String?) -> Unit) = call(onDone) {
        if (existing) api.updateHost(req.name, req) else api.addHost(req)
    }

    fun removeHost(host: String, onDone: (Unit?, String?) -> Unit) = call(onDone) { api.deleteHost(host) }

    fun scanHost(host: String, onDone: (Unit?, String?) -> Unit) = call(onDone) { api.scanHost(host) }

    /** "" clears it: new sessions then start on the most recently used host. */
    fun setDefaultHost(host: String, onDone: (Unit?, String?) -> Unit) = call(onDone) {
        val saved = api.updateSettings(JsonObject(api.settings() + ("default_host" to JsonPrimitive(host))))
        _state.update { it.copy(settings = saved) }
    }

    fun setStarred(ref: SessionRef, on: Boolean, onError: (String) -> Unit) =
        patchIcon(ref, mapOf("starred" to JsonPrimitive(on)), onError)

    fun setKeepAwake(ref: SessionRef, on: Boolean, onError: (String) -> Unit) =
        patchIcon(ref, mapOf("keep_awake" to JsonPrimitive(on)), onError)

    fun setTags(ref: SessionRef, tags: List<String>, onError: (String) -> Unit) =
        patchIcon(ref, mapOf("tags" to JsonArray(normalizeTags(tags).map { JsonPrimitive(it) })), onError)

    fun setIcon(ref: SessionRef, icon: SessionIcon, onError: (String) -> Unit) =
        patchIcon(ref, mapOf("icon" to JsonPrimitive(icon.icon), "color" to JsonPrimitive(icon.color)), onError)

    /**
     * Change some fields of a session's icon entry. Shown at once and undone
     * if saving fails. The PUT replaces the whole entry, so it starts from a
     * fresh copy to keep every other field, including unknown ones.
     */
    private fun patchIcon(
        ref: SessionRef,
        change: Map<String, JsonElement>,
        onError: (String) -> Unit,
    ) {
        val key = iconKey(ref)
        fun show(entry: JsonObject) = _state.update { it.copy(icons = it.icons + (key to entry)) }
        val before = _state.value.icons[key] ?: JsonObject(emptyMap())
        show(JsonObject(before + change))
        iconWritesPending++
        viewModelScope.launch {
            try {
                iconLock.withLock {
                    val current = api.sessionIcons()[key] ?: JsonObject(emptyMap())
                    api.setSessionIcon(ref.host, ref.name, JsonObject(current + change))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show(before)
                onError(SshToGoClient.errorMessage(e))
            } finally {
                iconWritesPending--
                iconWrites++
            }
            refresh()
        }
    }

    /** Recolour a tag everywhere. */
    fun setTagColor(tag: String, hue: Int, onError: (String) -> Unit) {
        val before = _state.value.tagColors
        _state.update { it.copy(tagColors = before + (tag to hue)) }
        viewModelScope.launch {
            try {
                api.setTagColor(tag, TagColorRequest(hue))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(tagColors = before) }
                onError(SshToGoClient.errorMessage(e))
            }
        }
    }
}

/** The view model for [profile], scoped to the activity so every screen shares it. */
@Composable
fun homeViewModel(profile: ServerProfile): HomeViewModel = viewModel(
    viewModelStoreOwner = LocalContext.current as ComponentActivity,
    key = "home:${profile.id}:${profile.baseUrl}:${profile.token.hashCode()}",
    factory = viewModelFactory { initializer { HomeViewModel(profile) } },
)

/** Keep [vm] fresh while the calling screen is in the foreground. */
@Composable
fun PollWhileVisible(vm: HomeViewModel) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.poll() }
    }
}
