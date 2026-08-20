package com.openmausbot.companion

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.openmausbot.companion.ui.ChatScreen
import com.openmausbot.companion.ui.ComputerScreen
import com.openmausbot.companion.ui.PairingScreen
import com.openmausbot.companion.ui.RosterScreen
import com.openmausbot.companion.ui.SettingsScreen
import com.openmausbot.companion.ui.theme.OpenMausTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = (application as OpenMausApp).session
        handleIntent(intent, session)
        setContent {
            OpenMausTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppRoot(session)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent, (application as OpenMausApp).session)
    }

    private fun handleIntent(intent: Intent?, session: Session) {
        val data = intent?.dataString ?: return
        session.receivePairingUrl(data)
    }
}

@Composable
private fun AppRoot(session: Session) {
    val snap by session.snapshot.collectAsState()
    DisposableEffect(session) {
        val observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                session.connect()
            }

            override fun onStop(owner: LifecycleOwner) {
                session.disconnect()
            }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(observer)
        session.connect()
        onDispose {
            ProcessLifecycleOwner.get().lifecycle.removeObserver(observer)
        }
    }

    when (snap.status) {
        Session.Status.UNPAIRED -> PairingScreen(session)
        Session.Status.UNAUTHORIZED -> UnpairedScreen(session)
        else -> PairedNav(session)
    }

    snap.actionError?.let { message ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = session::clearActionError,
            confirmButton = { Button(onClick = session::clearActionError) { Text("OK") } },
            title = { Text("Something went wrong") },
            text = { Text(message) },
        )
    }
}

@Composable
private fun UnpairedScreen(session: Session) {
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text("This phone was unpaired", style = MaterialTheme.typography.headlineSmall)
        Text(
            "It was removed from the computer's companion settings, or the pairing was reset.",
            modifier = Modifier.padding(vertical = 12.dp),
        )
        Button(onClick = session::signOut) { Text("Pair again") }
    }
}

@Composable
private fun PairedNav(session: Session) {
    val nav = rememberNavController()
    val snap by session.snapshot.collectAsState()
    NavHost(navController = nav, startDestination = "roster") {
        composable("roster") {
            RosterScreen(
                session = session,
                onOpenChat = { chat ->
                    val kind = if (chat is Chat.BotChat) "bot" else "room"
                    nav.navigate("chat/$kind/${chat.id}")
                },
                onSettings = { nav.navigate("settings") },
            )
        }
        composable("settings") { SettingsScreen(session, onBack = { nav.popBackStack() }) }
        composable(
            "chat/{kind}/{id}",
            arguments = listOf(
                navArgument("kind") { type = NavType.StringType },
                navArgument("id") { type = NavType.StringType },
            ),
        ) { entry ->
            val kind = entry.arguments?.getString("kind")
            val id = entry.arguments?.getString("id")
            val chat = when (kind) {
                "bot" -> snap.state.bot(id.orEmpty())?.let { Chat.BotChat(it) }
                "room" -> snap.state.rooms.firstOrNull { it.id == id }?.let { Chat.RoomChat(it) }
                else -> null
            }
            if (chat == null) {
                nav.popBackStack()
            } else {
                ChatScreen(
                    session = session,
                    chat = chat,
                    onBack = { nav.popBackStack() },
                    onComputer = {
                        if (chat is Chat.BotChat) nav.navigate("computer/${chat.id}")
                    },
                )
            }
        }
        composable("computer/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            val bot = snap.state.bot(entry.arguments?.getString("id").orEmpty())
            if (bot == null) nav.popBackStack()
            else ComputerScreen(session, Chat.BotChat(bot), onBack = { nav.popBackStack() })
        }
    }
}
