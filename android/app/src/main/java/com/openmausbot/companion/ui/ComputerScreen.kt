package com.openmausbot.companion.ui

import android.graphics.BitmapFactory
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import com.openmausbot.companion.Chat
import com.openmausbot.companion.Session

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComputerScreen(session: Session, chat: Chat.BotChat, onBack: () -> Unit) {
    val snap by session.snapshot.collectAsState()
    var joinUrl by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }

    DisposableEffect(chat.bot.id) {
        session.watchScreen()
        onDispose { session.stopWatchingScreen(chat.bot.id) }
    }

    LaunchedEffect(chat.bot.id) {
        session.cloudDesktop(chat.bot) { url, error ->
            joinUrl = url
            warning = error
        }
    }

    val frame = snap.state.screens[chat.bot.id]
    val bitmap = remember(frame?.png) {
        frame?.data?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${chat.name}'s computer") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                joinUrl != null -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                webViewClient = WebViewClient()
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                loadUrl(joinUrl!!)
                            }
                        },
                    )
                }
                bitmap != null -> {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Live computer",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
                warning != null -> Text(warning!!)
                else -> Text("Waiting for a live frame…")
            }
        }
    }
}
