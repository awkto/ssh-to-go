package io.sshtogo.android.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ThemeMode(val label: String) { SYSTEM("Follow system"), DARK("Dark"), LIGHT("Light") }

enum class SessionSort(val label: String) {
    ACTIVITY("Recent activity"),
    OPENED("Recently opened"),
    CREATED("Newest created"),
    NAME("Name"),
    TAG("Tag"),
}

enum class SessionGrouping(val label: String) { FAVOURITES("Favourites on top"), STATUS("Status") }

/**
 * Non-sensitive device-wide preferences. Server profile tokens stay in
 * EncryptedSharedPreferences (ServerProfileStore); everything that's just
 * UX state lives here in plain SharedPreferences so it survives backups
 * and doesn't depend on a master key.
 *
 * State-observed values (themeMode, terminalPaletteName) are backed by
 * Compose mutableStateOf so callers that read them in a Composable
 * automatically recompose when they're updated.
 */
class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** App theme: follow system, force dark, or force light. Recomposes on change. */
    private val themeModeState = mutableStateOf(loadThemeMode())
    var themeMode: ThemeMode
        get() = themeModeState.value
        set(value) {
            themeModeState.value = value
            prefs.edit().putString(KEY_THEME_MODE, value.name).apply()
        }

    private fun loadThemeMode(): ThemeMode =
        runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, "SYSTEM") ?: "SYSTEM") }
            .getOrDefault(ThemeMode.SYSTEM)

    /** Order of the session list. An app updated from before 0.11 keeps its old choice. */
    private val sortState = mutableStateOf(
        runCatching { SessionSort.valueOf(prefs.getString(KEY_SORT, null)!!) }.getOrDefault(
            if (prefs.getBoolean(KEY_SORT_BY_RECENT, true)) SessionSort.ACTIVITY else SessionSort.NAME
        )
    )
    var sessionSort: SessionSort
        get() = sortState.value
        set(value) {
            sortState.value = value
            prefs.edit().putString(KEY_SORT, value.name).apply()
        }

    /** Sections of the session list. */
    private val groupingState = mutableStateOf(
        runCatching { SessionGrouping.valueOf(prefs.getString(KEY_GROUPING, null)!!) }
            .getOrDefault(SessionGrouping.FAVOURITES)
    )
    var sessionGrouping: SessionGrouping
        get() = groupingState.value
        set(value) {
            groupingState.value = value
            prefs.edit().putString(KEY_GROUPING, value.name).apply()
        }

    /** Session list filter: "" = all, one of the ":…" filters in SessionList.kt, or a tag. */
    private val filterState = mutableStateOf(prefs.getString(KEY_TAG_FILTER, "") ?: "")
    var sessionFilter: String
        get() = filterState.value
        set(value) {
            filterState.value = value
            prefs.edit().putString(KEY_TAG_FILTER, value).apply()
        }

    /** Sessions as thumbnails of their screens instead of a list. */
    private val thumbnailsState = mutableStateOf(prefs.getBoolean(KEY_THUMBNAILS, false))
    var showThumbnails: Boolean
        get() = thumbnailsState.value
        set(value) {
            thumbnailsState.value = value
            prefs.edit().putBoolean(KEY_THUMBNAILS, value).apply()
        }

    /** Host the last session was created on, per server. Used when the server has no default host. */
    fun lastHost(profileId: String): String = prefs.getString(KEY_NS_HOST_PREFIX + profileId, "") ?: ""

    fun setLastHost(profileId: String, host: String) {
        prefs.edit().putString(KEY_NS_HOST_PREFIX + profileId, host).apply()
    }

    /**
     * New Session form: last-used values, persisted so a repeat create is
     * just tap-+, tap-Create — the mobile analog of the web form's
     * localStorage defaults and stogo's ~/.config defaults. The directory
     * and command are stored AS TYPED ($name and all): the template is the
     * useful default, its expansion is one session's worth.
     * An empty newSessionDir means "never set" — fall back to the server's
     * new_session_dir setting.
     */
    var newSessionDir: String
        get() = prefs.getString(KEY_NS_DIR, "") ?: ""
        set(value) { prefs.edit().putString(KEY_NS_DIR, value).apply() }

    var newSessionCommand: String
        get() = prefs.getString(KEY_NS_COMMAND, "") ?: ""
        set(value) { prefs.edit().putString(KEY_NS_COMMAND, value).apply() }

    var newSessionCreateDir: Boolean
        get() = prefs.getBoolean(KEY_NS_CREATE_DIR, true)
        set(value) { prefs.edit().putBoolean(KEY_NS_CREATE_DIR, value).apply() }

    /** Terminal font size in sp. Default 14, range [TerminalFontSizeMinSp, TerminalFontSizeMaxSp]. */
    private val fontSizeState = mutableFloatStateOf(prefs.getFloat(KEY_FONT_SIZE_SP, DEFAULT_FONT_SIZE_SP))
    var terminalFontSizeSp: Float
        get() = fontSizeState.floatValue.coerceIn(TerminalFontSizeMinSp, TerminalFontSizeMaxSp)
        set(value) {
            fontSizeState.floatValue = value.coerceIn(TerminalFontSizeMinSp, TerminalFontSizeMaxSp)
            prefs.edit().putFloat(KEY_FONT_SIZE_SP, fontSizeState.floatValue).apply()
        }

    /** Palette for sessions that haven't been given their own. */
    private val defaultPaletteState =
        mutableStateOf(prefs.getString(KEY_DEFAULT_PALETTE, DEFAULT_PALETTE_NAME) ?: DEFAULT_PALETTE_NAME)
    var defaultPalette: String
        get() = defaultPaletteState.value
        set(value) {
            defaultPaletteState.value = value
            prefs.edit().putString(KEY_DEFAULT_PALETTE, value).apply()
        }

    /**
     * Per-session terminal palette. Keyed by (host, sessionName) so each
     * tmux session keeps its own colour scheme.
     *
     * The internal map is state-backed so picker UIs reading it recompose
     * when palettes are reassigned.
     */
    private val paletteMap: MutableMap<String, String> = mutableStateMapOf<String, String>().apply {
        // Load any previously-persisted palette assignments from prefs.
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(KEY_PALETTE_PREFIX) && v is String) {
                put(k.removePrefix(KEY_PALETTE_PREFIX), v)
            }
        }
    }

    fun paletteFor(host: String, session: String): String =
        paletteMap[paletteKey(host, session)] ?: defaultPalette

    fun setPaletteFor(host: String, session: String, name: String) {
        val k = paletteKey(host, session)
        paletteMap[k] = name
        prefs.edit().putString(KEY_PALETTE_PREFIX + k, name).apply()
    }

    private fun paletteKey(host: String, session: String): String =
        host + "\u0000" + session

    companion object {
        private const val PREFS_NAME = "ssh-to-go-app"
        private const val KEY_FONT_SIZE_SP = "terminal_font_size_sp"
        private const val KEY_PALETTE_PREFIX = "palette."
        private const val KEY_THEME_MODE = "app_theme_mode"
        private const val KEY_SORT_BY_RECENT = "sort_sessions_by_recent"
        private const val KEY_TAG_FILTER = "dashboard_tag_filter"
        private const val KEY_SORT = "session_sort"
        private const val KEY_GROUPING = "session_grouping"
        private const val KEY_THUMBNAILS = "session_thumbnails"
        private const val KEY_DEFAULT_PALETTE = "default_palette"
        private const val KEY_NS_HOST_PREFIX = "new_session_host."
        private const val KEY_NS_DIR = "new_session_dir"
        private const val KEY_NS_COMMAND = "new_session_command"
        private const val KEY_NS_CREATE_DIR = "new_session_create_dir"
        const val DEFAULT_FONT_SIZE_SP = 14f
        const val DEFAULT_PALETTE_NAME = "DEFAULT"
        const val TerminalFontSizeMinSp = 8f
        const val TerminalFontSizeMaxSp = 28f
    }
}
