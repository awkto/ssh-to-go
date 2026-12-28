package io.sshtogo.android.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.ServerProfile
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.terminal.SessionRefSaver
import io.sshtogo.android.terminal.TerminalScreen
import io.sshtogo.android.ui.add.AddServerScreen
import io.sshtogo.android.ui.home.HomeScreen

object Routes {
    const val AddServer = "servers/add"

    /** The active server's sessions, hosts and settings, and the terminal on top of them. */
    const val Home = "home"
}

@Composable
fun SshToGoApp() {
    val nav = rememberNavController()
    val store = SshToGoApplication.instance.profileStore
    val profiles by store.profiles.collectAsState()
    val activeId by store.activeId.collectAsState()

    // Fixed at launch: a changed start destination makes NavHost start over.
    val start = remember { if (profiles.isEmpty()) Routes.AddServer else Routes.Home }

    Surface(modifier = Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = start) {
            composable(Routes.AddServer) {
                AddServerScreen(
                    onAdded = { profile ->
                        store.setActive(profile.id)
                        nav.navigate(Routes.Home) { popUpTo(0) { inclusive = true } }
                    },
                    onCancel = { if (profiles.isNotEmpty()) nav.popBackStack() },
                )
            }
            composable(Routes.Home) {
                val profile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
                if (profile == null) {
                    // The last server was just removed.
                    LaunchedEffect(Unit) { nav.navigate(Routes.AddServer) { popUpTo(0) { inclusive = true } } }
                } else {
                    // Keyed on the server, so switching resets sheets and
                    // dialogs that belong to the previous one.
                    key(profile.id) {
                        HomeWithTerminal(profile, onAddServer = { nav.navigate(Routes.AddServer) })
                    }
                }
            }
        }
    }
}

/**
 * The terminal is a card over the home screen: opening a session slides it up,
 * pulling it down uncovers the page it was opened from, as it was left.
 */
@Composable
private fun HomeWithTerminal(profile: ServerProfile, onAddServer: () -> Unit) {
    var open by rememberSaveable(stateSaver = SessionRefSaver) { mutableStateOf<SessionRef?>(null) }
    // Tells openings apart: the same session can be tapped while it slides away.
    var openings by rememberSaveable { mutableIntStateOf(0) }
    // How far the terminal is down: 0 = it fills the screen, 1 = gone.
    val pull = remember { mutableFloatStateOf(if (open == null) 1f else 0f) }
    val uncovered by remember { derivedStateOf { pull.floatValue > 0f } }
    val pages = rememberSaveableStateHolder()

    if (open == null || uncovered) {
        // Not kept running behind the terminal; its state is.
        pages.SaveableStateProvider("home") {
            HomeScreen(profile, onAddServer, onOpenSession = { open = it; openings++ })
        }
    }
    open?.let { ref ->
        val opening = openings
        key(opening) {
            // Unless another one was opened in the meantime.
            TerminalScreen(profile, ref, pull, onGone = { if (openings == opening) { pull.floatValue = 1f; open = null } })
        }
    }
}
