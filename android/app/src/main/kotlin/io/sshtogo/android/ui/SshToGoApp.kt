package io.sshtogo.android.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.terminal.TerminalScreen
import io.sshtogo.android.ui.add.AddServerScreen
import io.sshtogo.android.ui.home.HomeScreen
import java.net.URLEncoder

object Routes {
    const val AddServer = "servers/add"

    /** The active server's sessions, hosts and settings. */
    const val Home = "home"

    const val Terminal = "terminal/{profileId}/{hostName}/{sessionName}"
    fun terminal(profileId: String, ref: SessionRef): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        return "terminal/${enc(profileId)}/${enc(ref.host)}/${enc(ref.name)}"
    }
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
                        HomeScreen(
                            profile = profile,
                            onAddServer = { nav.navigate(Routes.AddServer) },
                            onOpenSession = { nav.navigate(Routes.terminal(profile.id, it)) { launchSingleTop = true } },
                        )
                    }
                }
            }
            composable(Routes.Terminal) { entry ->
                fun arg(name: String) = entry.arguments?.getString(name).orEmpty()
                val profile = profiles.firstOrNull { it.id == arg("profileId") }
                if (profile == null) {
                    LaunchedEffect(Unit) { nav.popBackStack() }
                } else {
                    TerminalScreen(
                        profile = profile,
                        initial = SessionRef(arg("hostName"), arg("sessionName")),
                        onBack = { nav.popBackStack(Routes.Home, inclusive = false) },
                    )
                }
            }
        }
    }
}
