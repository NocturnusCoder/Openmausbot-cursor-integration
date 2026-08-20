package com.openmausbot.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openmausbot.companion.Discovery
import com.openmausbot.companion.Session
import com.openmausbot.companion.core.Connection
import com.openmausbot.companion.core.PairingInvite
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(session: Session) {
    val context = LocalContext.current
    val discovery = remember { Discovery(context) }
    val found by discovery.snapshot.collectAsState()
    val snap by session.snapshot.collectAsState()

    var manualAddress by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<Connection?>(null) }
    var credential by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var searchedLongEnough by remember { mutableStateOf(false) }
    var confirmInvite by remember { mutableStateOf<PairingInvite?>(null) }

    DisposableEffect(Unit) {
        discovery.start()
        onDispose { discovery.stop() }
    }
    LaunchedEffect(Unit) {
        delay(8_000)
        searchedLongEnough = true
    }
    LaunchedEffect(snap.pairingInvite) {
        snap.pairingInvite?.let {
            confirmInvite = it
            session.consumePairingInvite()
        }
    }

    fun accept(invite: PairingInvite) {
        confirmInvite = invite
        scanning = false
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Pair with a computer") }) }) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(16.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val selected = chosen
            if (selected != null) {
                Text("Pairing with ${selected.name}", style = MaterialTheme.typography.titleMedium)
                Text(selected.urlString, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("Six-digit code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        val cred = credential ?: code
                        if (cred.isNotEmpty()) session.pair(selected, cred, session.deviceName)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = (credential != null) || code.length == 6,
                ) { Text("Connect") }
                TextButton(onClick = { chosen = null; credential = null; code = "" }) { Text("Choose a different computer") }
            } else {
                Text("On your computer", style = MaterialTheme.typography.titleMedium)
                Text("1. Open OpenMausBot → Settings → Companion")
                Text("2. Choose Set up a phone")
                Button(
                    onClick = { scanning = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.padding(6.dp))
                    Text("Scan QR code")
                }
                Text(
                    "Scan the QR code, check the computer name, and confirm. The address and one-time credential are filled securely for you.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )

                Text("On this network", style = MaterialTheme.typography.titleMedium)
                if (found.failure != null) {
                    Text(found.failure!!, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (found.found.isEmpty()) {
                    CircularProgressIndicator()
                    Text("Looking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (searchedLongEnough) {
                        Text(
                            "Nothing found yet. Check that this phone and your computer are on the same Wi-Fi network — a guest network often blocks them from seeing each other. You can always enter the address below instead.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "If it never appears, install Tailscale on both and sign in to the same account — the Companion panel will then show a name ending in .ts.net to enter below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                found.found.forEach { service ->
                    OutlinedButton(
                        onClick = { chosen = service.toConnection() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(service.name) }
                }

                Text("Or enter an address", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = manualAddress,
                    onValueChange = { manualAddress = it },
                    label = { Text("host or host:8810") },
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("A Tailscale MagicDNS name ending in .ts.net works away from home.") },
                )
                Button(
                    onClick = { Connection.parse(manualAddress)?.let { chosen = it } },
                    enabled = Connection.parse(manualAddress) != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Use this address") }
            }
        }
    }

    if (scanning) {
        Dialog(onDismissRequest = { scanning = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize()) {
                QrScanner(
                    onResult = { payload ->
                        val invite = PairingInvite.parse(payload)
                        if (invite != null) accept(invite)
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { scanning = false }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    }

    confirmInvite?.let { invite ->
        Dialog(onDismissRequest = { confirmInvite = null }) {
            Card(Modifier.padding(16.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Pair with this computer?", style = MaterialTheme.typography.titleMedium)
                    Text(invite.connection.name, style = MaterialTheme.typography.titleLarge)
                    Text(invite.connection.urlString, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = {
                            chosen = invite.connection
                            credential = invite.credential
                            session.pair(invite.connection, invite.credential, session.deviceName)
                            confirmInvite = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Confirm and pair") }
                    TextButton(onClick = { confirmInvite = null }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                }
            }
        }
    }
}
