package com.openmausbot.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.openmausbot.companion.Session
import com.openmausbot.companion.core.Markdown
import com.openmausbot.companion.core.MarkdownBlock
import com.openmausbot.companion.core.Message
import com.openmausbot.companion.core.MessageKind
import com.openmausbot.companion.core.MessageRole
import com.openmausbot.companion.core.OptionCard
import com.openmausbot.companion.ui.theme.MausPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    session: Session,
    chat: Chat,
    onBack: () -> Unit,
    onComputer: () -> Unit,
) {
    val snap by session.snapshot.collectAsState()
    val liveChat = when (chat) {
        is Chat.BotChat -> snap.state.bot(chat.id)?.let { Chat.BotChat(it) } ?: chat
        is Chat.RoomChat -> snap.state.rooms.firstOrNull { it.id == chat.id }?.let { Chat.RoomChat(it) } ?: chat
    }
    val messages = remember(snap.generation, liveChat.threadId) {
        snap.state.visibleTranscript(liveChat.threadId)
    }
    val streaming = snap.state.streaming[liveChat.threadId]
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }

    LaunchedEffect(messages.size, streaming) {
        if (messages.isNotEmpty() || !streaming.isNullOrEmpty()) {
            listState.animateScrollToItem(maxOf(messages.size - 1, 0))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(liveChat.name)
                        if (liveChat.busy) {
                            Text("Working…", style = MaterialTheme.typography.labelSmall, color = MausPalette.color(liveChat.color))
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (liveChat is Chat.BotChat && liveChat.bot.computer == "cloud" && liveChat.bot.cloudBackend != "vps") {
                        IconButton(onClick = onComputer) { Icon(Icons.Outlined.Computer, contentDescription = "Computer") }
                    }
                    if (liveChat is Chat.BotChat && liveChat.busy) {
                        IconButton(onClick = { session.interrupt(liveChat.bot) }) {
                            Icon(Icons.Outlined.Stop, contentDescription = "Stop")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (snap.state.hasMore[liveChat.threadId] == true) {
                    item {
                        TextButton(onClick = { session.loadOlder(liveChat.threadId) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Load earlier messages")
                        }
                    }
                }
                items(messages, key = { it.id }) { message ->
                    MessageBubble(session, liveChat, message)
                }
                if (!streaming.isNullOrEmpty()) {
                    item {
                        BotBubble(liveChat.color) { MarkdownBody(streaming) }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message") },
                    maxLines = 6,
                )
                IconButton(
                    onClick = {
                        val text = draft.trim()
                        if (text.isNotEmpty()) {
                            session.send(text, liveChat)
                            draft = ""
                        }
                    },
                    enabled = draft.isNotBlank(),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send")
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(session: Session, chat: Chat, message: Message) {
    when (message.kind) {
        MessageKind.OPTIONS -> ApprovalCard(session, chat, message)
        MessageKind.ACTIVITY -> {
            val name = message.tool?.name ?: "Working"
            Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        MessageKind.SCREEN -> Text("Screenshot", color = MaterialTheme.colorScheme.onSurfaceVariant)
        MessageKind.TEXT, MessageKind.UNKNOWN -> {
            val mine = message.role == MessageRole.USER
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                val shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (mine) 18.dp else 4.dp,
                    bottomEnd = if (mine) 4.dp else 18.dp,
                )
                Column(
                    Modifier
                        .widthIn(max = 320.dp)
                        .clip(shape)
                        .background(if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                ) {
                    if (!mine && chat is Chat.RoomChat) {
                        Text(message.from?.name ?: chat.name, color = MausPalette.color(message.from?.color ?: chat.color), style = MaterialTheme.typography.labelSmall)
                    }
                    MarkdownBody(message.text.orEmpty(), onUser = mine)
                }
            }
        }
    }
}

@Composable
private fun BotBubble(color: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(12.dp),
        ) { content() }
    }
}

@Composable
private fun ApprovalCard(session: Session, chat: Chat, message: Message) {
    val card = message.card ?: return
    val tint = MausPalette.color(chat.color)
    var answering by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (card.isPending) tint.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (card.isPending) {
            Text("${chat.name} is waiting on you", color = tint, style = MaterialTheme.typography.labelLarge)
        }
        Text(card.title, style = MaterialTheme.typography.titleMedium)
        if (card.subtitle.isNotEmpty()) {
            Text(card.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        card.held?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (card.isPending) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                card.options.forEach { option ->
                    val refusal = option.equals("Deny", ignoreCase = true)
                    Button(
                        onClick = {
                            answering = true
                            session.answer(chat.threadId, card, option)
                        },
                        enabled = !answering,
                        modifier = Modifier.weight(1f),
                        colors = if (refusal) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface)
                        } else {
                            ButtonDefaults.buttonColors(containerColor = tint)
                        },
                    ) { Text(option) }
                }
            }
            if (card.allowKey != null && chat is Chat.BotChat) {
                val allow = card.options.firstOrNull { it.equals("Allow", ignoreCase = true) }
                    ?: card.options.firstOrNull { !it.equals("Deny", ignoreCase = true) }
                if (allow != null) {
                    TextButton(
                        onClick = {
                            answering = true
                            session.alwaysAllow(chat.bot, card)
                            session.answer(chat.threadId, card, allow)
                        },
                        enabled = !answering,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Always allow this tool") }
                }
            }
        } else if (card.answered != null) {
            Text(card.answered ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MarkdownBody(source: String, onUser: Boolean = false) {
    val color = if (onUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Markdown.blocks(source).forEach { block ->
            when (block) {
                is MarkdownBlock.Paragraph -> Text(block.text, color = color)
                is MarkdownBlock.Heading -> Text(block.text, color = color, style = MaterialTheme.typography.titleMedium)
                is MarkdownBlock.Bullet -> Text("• ${block.text}", color = color, modifier = Modifier.padding(start = (block.indent * 12).dp))
                is MarkdownBlock.Ordered -> Text("${block.number}. ${block.text}", color = color, modifier = Modifier.padding(start = (block.indent * 12).dp))
                is MarkdownBlock.Code -> Text(
                    block.text,
                    color = color,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f))
                        .padding(8.dp),
                )
                is MarkdownBlock.Quote -> Text(block.text, color = color.copy(alpha = 0.8f))
                MarkdownBlock.Rule -> Spacer(Modifier.size(8.dp))
            }
        }
    }
}
