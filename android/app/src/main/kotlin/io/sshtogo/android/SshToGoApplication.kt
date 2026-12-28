package io.sshtogo.android

import android.app.Application
import io.sshtogo.android.data.AppPreferences
import io.sshtogo.android.data.OpenedSessions
import io.sshtogo.android.data.ServerProfileStore
import io.sshtogo.android.terminal.TerminalPool

class SshToGoApplication : Application() {
    lateinit var profileStore: ServerProfileStore
        private set
    lateinit var prefs: AppPreferences
        private set

    /** Sessions opened during this app run, driving the terminal swipe carousel. */
    val openedSessions: OpenedSessions = OpenedSessions()

    val terminals = TerminalPool()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // UI_HIDDEN only says the app left the screen, not that memory is short.
        if (level != TRIM_MEMORY_UI_HIDDEN) terminals.onTrimMemory()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        profileStore = ServerProfileStore(this)
        prefs = AppPreferences(this)
    }

    companion object {
        lateinit var instance: SshToGoApplication
            private set
    }
}
