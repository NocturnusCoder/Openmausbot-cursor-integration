package com.openmausbot.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.openmausbot.companion.Chat
import com.openmausbot.companion.ChatSummary
import com.openmausbot.companion.ChatUpdate
import com.openmausbot.companion.Session
import com.openmausbot.companion.chatSummaries
import com.openmausbot.companion.core.SearchHit
import com.openmausbot.companion.ui.theme.MausPalette
import com.openmausbot.companion.updates

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RosterScreen(
    session: Session,
    onOpenChat: (Chat) -> Unit,
    onSettings: () -> Unit,
) {
    val snap by session.snapshot.collectAsState()
    val summaries = remember(snap.generation) { snap.state.chatSummaries }
    val updates = remember(snap.generation) { snap.state.updates }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }

    val filtered = if (query.isBlank()) summaries else summaries.filter {
        it.chat.name.contains(query, ignoreCase = true) || it.preview.contains(query, ignoreCase = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OpenMausBot") },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { session.createBot { onOpenChat(Chat.BotChat(it)) } }) {
                Icon(Icons.Outlined.Add, contentDescription = "New bot")
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            StatusBanner(session)
            TextField(
                value = query,
                onValueChange = {
                    query = it
                    if (it.isNotBlank()) session.search(it) { hits = it }
                    else hits = emptyList()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
                singleLine = true,
            )
            if (updates.isNotEmpty() && query.isBlank()) {
                UpdatesStrip(updates, onOpenChat)
            }
            if (filtered.isEmpty() && hits.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isBlank()) "No bots yet. Bots you create on your computer show up here."
                        else "Nothing matches “$query”.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                    if (hits.isNotEmpty()) {
                        item { SectionLabel("Messages") }
                        items(hits, key = { it.id }) { hit ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { summaries.firstOrNull { it.chat.threadId == hit.threadId }?.let { onOpenChat(it.chat) } }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(hit.name, style = MaterialTheme.typography.titleSmall)
                                Text(hit.snippet, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                        }
                        item { SectionLabel("Chats") }
                    }
                    items(filtered, key = { it.id }) { summary ->
                        ChatRow(summary, waiting = updates.any { it.chat.id == summary.id && it.kind == ChatUpdate.Kind.NEEDS_YOU }) {
                            onOpenChat(summary.chat)
                            session.markRead(summary.chat)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdatesStrip(updates: List<ChatUpdate>, onOpen: (Chat) -> Unit) {
    Column(Modifier.padding(bottom = 8.dp)) {
        SectionLabel("Updates")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(updates, key = { it.id }) { update ->
                Column(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onOpen(update.chat) }
                        .padding(12.dp)
                        .fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MausAvatar(update.chat.color, 28.dp)
                        Spacer(Modifier.size(8.dp))
                        Text(update.chat.name, style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        when (update.kind) {
                            ChatUpdate.Kind.NEEDS_YOU -> "Needs you"
                            ChatUpdate.Kind.WORKING -> "Working"
                            ChatUpdate.Kind.TO_REVIEW -> "To review"
                        },
                        color = MausPalette.color(update.chat.color),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(update.line, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ChatRow(summary: ChatSummary, waiting: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            MausAvatar(summary.chat.color, 48.dp)
            if (summary.chat.unread) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MausPalette.color(summary.chat.color)),
                )
            }
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(summary.chat.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (waiting) Text("waiting on you", color = MausPalette.color(summary.chat.color), style = MaterialTheme.typography.labelSmall)
            }
            if (summary.chat.subtitle.isNotBlank()) {
                Text(summary.chat.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            Text(summary.preview, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
fun StatusBanner(session: Session) {
    val snap by session.snapshot.collectAsState()
    val text = when (snap.status) {
        Session.Status.CONNECTING -> "Connecting…"
        Session.Status.OFFLINE -> snap.statusDetail ?: "Offline"
        Session.Status.LIVE -> null
        else -> null
    } ?: return
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
