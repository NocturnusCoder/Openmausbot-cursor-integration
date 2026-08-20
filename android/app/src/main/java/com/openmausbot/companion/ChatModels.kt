package com.openmausbot.companion

import com.openmausbot.companion.core.Bot
import com.openmausbot.companion.core.CompanionState
import com.openmausbot.companion.core.Message
import com.openmausbot.companion.core.MessageKind
import com.openmausbot.companion.core.OptionCard
import com.openmausbot.companion.core.Room

sealed class Chat {
    abstract val id: String
    abstract val threadId: String
    abstract val name: String
    abstract val subtitle: String
    abstract val unread: Boolean
    abstract val busy: Boolean
    abstract val color: String

    data class BotChat(val bot: Bot) : Chat() {
        override val id: String get() = bot.id
        override val threadId: String get() = bot.threadId
        override val name: String get() = bot.name
        override val subtitle: String get() = bot.title
        override val unread: Boolean get() = bot.unread
        override val busy: Boolean get() = bot.busy == true
        override val color: String get() = bot.color
    }

    data class RoomChat(val room: Room) : Chat() {
        override val id: String get() = room.id
        override val threadId: String get() = room.threadId
        override val name: String get() = room.name
        override val subtitle: String get() = "${room.memberIds.size} bots"
        override val unread: Boolean get() = room.unread
        override val busy: Boolean get() = room.busyBotId != null
        override val color: String get() = "blue"
    }
}

data class ChatSummary(
    val chat: Chat,
    val preview: String,
    val lastActivity: Double,
    val pinned: Boolean,
) {
    val id: String get() = chat.id
}

data class ChatUpdate(
    val chat: Chat,
    val kind: Kind,
    val line: String,
    val card: OptionCard?,
) {
    enum class Kind { NEEDS_YOU, WORKING, TO_REVIEW }
    val id: String get() = chat.id
}

fun CompanionState.chatForThread(threadId: String): Chat? {
    botForThread(threadId)?.let { return Chat.BotChat(it) }
    roomForThread(threadId)?.let { return Chat.RoomChat(it) }
    return null
}

val CompanionState.chatSummaries: List<ChatSummary>
    get() {
        val bots = bots.filter { it.hidden != true }.map { Chat.BotChat(it) }
        val rooms = rooms.map { Chat.RoomChat(it) }
        return (bots + rooms)
            .map { chat ->
                val last = visibleTranscript(chat.threadId).lastOrNull()
                ChatSummary(
                    chat = chat,
                    preview = preview(last),
                    lastActivity = last?.at ?: 0.0,
                    pinned = (chat as? Chat.BotChat)?.bot?.pinned == true,
                )
            }
            .sortedWith(
                compareByDescending<ChatSummary> { it.pinned }
                    .thenByDescending { it.chat.unread }
                    .thenByDescending { it.lastActivity },
            )
    }

val CompanionState.updates: List<ChatUpdate>
    get() {
        val out = mutableListOf<ChatUpdate>()
        val seen = mutableSetOf<String>()
        for (pending in pendingApprovals) {
            val chat = chatForThread(pending.threadId) ?: continue
            if (!seen.add(chat.id)) continue
            val card = pending.message.card
            out.add(
                ChatUpdate(
                    chat = chat,
                    kind = ChatUpdate.Kind.NEEDS_YOU,
                    line = card?.subtitle?.takeIf { it.isNotEmpty() } ?: card?.title.orEmpty(),
                    card = card,
                ),
            )
        }
        for (bot in bots.filter { it.hidden != true }) {
            val chat = Chat.BotChat(bot)
            if (chat.id in seen) continue
            when {
                bot.busy == true -> {
                    seen.add(chat.id)
                    out.add(ChatUpdate(chat, ChatUpdate.Kind.WORKING, workingLine(bot.threadId), null))
                }
                bot.unread -> {
                    seen.add(chat.id)
                    out.add(ChatUpdate(chat, ChatUpdate.Kind.TO_REVIEW, lastLine(bot.threadId), null))
                }
            }
        }
        for (room in rooms) {
            val chat = Chat.RoomChat(room)
            if (chat.id in seen) continue
            when {
                room.busyBotId != null -> {
                    seen.add(chat.id)
                    out.add(ChatUpdate(chat, ChatUpdate.Kind.WORKING, workingLine(room.threadId), null))
                }
                room.unread -> {
                    seen.add(chat.id)
                    out.add(ChatUpdate(chat, ChatUpdate.Kind.TO_REVIEW, lastLine(room.threadId), null))
                }
            }
        }
        return out.sortedBy { it.kind.ordinal }
    }

private fun CompanionState.workingLine(threadId: String): String {
    streaming[threadId]?.takeIf { it.isNotEmpty() }?.let {
        return it.takeLast(120).replace("\n", " ")
    }
    val last = visibleTranscript(threadId).lastOrNull()
    if (last?.kind == MessageKind.ACTIVITY) {
        last.tool?.name?.let { return it }
    }
    return "Working…"
}

private fun CompanionState.lastLine(threadId: String): String {
    val last = visibleTranscript(threadId).lastOrNull() ?: return ""
    return when (last.kind) {
        MessageKind.TEXT, MessageKind.UNKNOWN -> last.text.orEmpty()
        MessageKind.OPTIONS -> last.card?.title.orEmpty()
        MessageKind.ACTIVITY -> last.tool?.name.orEmpty()
        MessageKind.SCREEN -> "Screenshot"
    }
}

private fun preview(last: Message?): String {
    last ?: return ""
    return when (last.kind) {
        MessageKind.TEXT -> last.text.orEmpty()
        MessageKind.OPTIONS -> {
            val card = last.card ?: return ""
            if (card.isPending && card.subtitle.isNotEmpty()) card.subtitle else card.title
        }
        MessageKind.ACTIVITY -> last.tool?.name.orEmpty()
        MessageKind.SCREEN -> "Screenshot"
        MessageKind.UNKNOWN -> last.text.orEmpty()
    }
}
