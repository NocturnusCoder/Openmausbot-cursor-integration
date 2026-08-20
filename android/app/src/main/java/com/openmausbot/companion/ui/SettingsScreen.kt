package com.openmausbot.companion.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.openmausbot.companion.Session

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(session: Session, onBack: () -> Unit) {
    val snap by session.snapshot.collectAsState()
    val connection = snap.connection
    var address by remember(connection?.host, connection?.port) {
        mutableStateOf(connection?.let { "${it.host}:${it.port}" } ?: "")
    }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(connection?.name ?: "Not paired", style = MaterialTheme.typography.titleLarge)
            Text(
                when (snap.status) {
                    Session.Status.LIVE -> "Connected"
                    Session.Status.CONNECTING -> "Connecting…"
                    Session.Status.OFFLINE -> snap.statusDetail ?: "Offline"
                    Session.Status.UNAUTHORIZED -> "This phone was unpaired"
                    Session.Status.UNPAIRED -> "Not paired"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("Address") },
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Change this if you moved networks. A .ts.net name works over Tailscale.") },
            )
            Button(onClick = { session.updateAddress(address) }, modifier = Modifier.fillMaxWidth()) {
                Text("Use this address")
            }
            TextButton(
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/milind-soni/OpenMausBot")))
                },
            ) { Text("OpenMausBot on GitHub") }
            Button(
                onClick = session::signOut,
                modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text("Unpair this phone") }
        }
    }
}
