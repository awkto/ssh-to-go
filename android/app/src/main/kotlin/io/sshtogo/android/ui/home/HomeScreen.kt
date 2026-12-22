package io.sshtogo.android.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import io.sshtogo.android.data.ServerProfile
import io.sshtogo.android.data.SessionRef
import io.sshtogo.android.ui.theme.statusColors

private enum class Tab(val label: String, val icon: ImageVector) {
    SESSIONS("Sessions", Icons.Outlined.Terminal),
    HOSTS("Hosts", Icons.Outlined.Dns),
    SETTINGS("Settings", Icons.Outlined.Tune),
}

@Composable
fun HomeScreen(
    profile: ServerProfile,
    onAddServer: () -> Unit,
    onOpenSession: (SessionRef) -> Unit,
) {
    val vm = homeViewModel(profile)
    val state by vm.state.collectAsState()
    PollWhileVisible(vm)

    var tab by rememberSaveable { mutableStateOf(Tab.SESSIONS) }
    var query by rememberSaveable(profile.id) { mutableStateOf("") }
    // The New Session sheet: closed (null), open, or open for one host.
    var newOn by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = tab != Tab.SESSIONS) { tab = Tab.SESSIONS }

    newOn?.let { host ->
        NewSessionSheet(
            vm = vm,
            requestedHost = host.ifEmpty { null },
            onCreated = { newOn = null; onOpenSession(it) },
            onDismiss = { newOn = null },
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = statusColors.link,
                            selectedTextColor = statusColors.link,
                            indicatorColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        val modifier = Modifier.fillMaxSize().padding(pad)
        when (tab) {
            Tab.SESSIONS -> SessionsTab(
                vm, state, query, { query = it }, onAddServer, onOpenSession,
                onNewSession = { newOn = "" }, modifier = modifier,
            )
            Tab.HOSTS -> HostsTab(
                vm, state,
                onNewSession = { newOn = it },
                onShowSessions = { query = it; tab = Tab.SESSIONS },
                modifier = modifier,
            )
            Tab.SETTINGS -> SettingsTab(vm, state, onAddServer, modifier)
        }
    }
}
