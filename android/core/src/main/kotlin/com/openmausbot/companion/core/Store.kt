package com.openmausbot.companion.core

/**
 * The client's state, and the fold that maintains it.
 *
 * This mirrors the reducer in `src/state/store.tsx`, and is deliberately a
 * plain class with a pure [apply] rather than anything observable: the fold
 * is the part worth testing, and it should be testable without a server, a
 * socket, or a UI.
 */
class CompanionState {
    var bots: MutableList<Bot> = mutableListOf()
    var rooms: MutableList<Room> = mutableListOf()
    var messages: MutableMap<String, MutableList<Message>> = mutableMapOf()
    var hasMore: MutableMap<String, Boolean> = mutableMapOf()
    var cursor: String? = null
    var notifications: MutableList<NotificationFrame> = mutableListOf()
    var streaming: MutableMap<String, String> = mutableMapOf()
    var reasoning: MutableMap<String, String> = mutableMapOf()
    var screens: MutableMap<String, ScreenFrame> = mutableMapOf()

    fun transcript(threadId: String): List<Message> = messages[threadId] ?: emptyList()

    fun visibleTranscript(threadId: String): List<Message> {
        val all = transcript(threadId)
        val leafId = botForThread(threadId)?.activeLeafId ?: return all
        val byId = LinkedHashMap<String, Message>()
        for (message in all) byId[message.id] = message
        var current = byId[leafId] ?: return all
        val visible = mutableListOf<Message>()
        val visited = mutableSetOf<String>()
        while (visited.add(current.id)) {
            visible.add(current)
            val parentId = current.parentId ?: break
            current = byId[parentId] ?: break
        }
        return visible.asReversed()
    }

    fun bot(id: String): Bot? = bots.firstOrNull { it.id == id }

    fun botForThread(threadId: String): Bot? = bots.firstOrNull { it.threadId == threadId }

    fun roomForThread(threadId: String): Room? = rooms.firstOrNull { it.threadId == threadId }

    data class PendingApproval(val threadId: String, val message: Message)

    val pendingApprovals: List<PendingApproval>
        get() {
            val out = mutableListOf<PendingApproval>()
            val activeThreads = bots.map { it.threadId } + rooms.map { it.threadId }
            for (threadId in activeThreads) {
                for (message in visibleTranscript(threadId)) {
                    if (message.card?.isPending == true) {
                        out.add(PendingApproval(threadId, message))
                    }
                }
            }
            return out.sortedByDescending { it.message.at }
        }

    val unreadCount: Int
        get() = bots.count { it.unread && it.hidden != true } + rooms.count { it.unread }

    fun hydrate(fleet: Fleet) {
        bots = fleet.bots.toMutableList()
        rooms = fleet.groups.toMutableList()
        messages.clear()
        hasMore.clear()
        for (bot in fleet.bots) {
            messages[bot.threadId] = (bot.messages ?: emptyList()).toMutableList()
            hasMore[bot.threadId] = bot.hasMore ?: false
        }
        for (room in fleet.groups) {
            messages[room.threadId] = (room.messages ?: emptyList()).toMutableList()
            hasMore[room.threadId] = room.hasMore ?: false
        }
    }

    fun prepend(page: ThreadPage, threadId: String) {
        val existing = messages[threadId] ?: mutableListOf()
        val known = existing.map { it.id }.toSet()
        messages[threadId] = (page.messages.filter { it.id !in known } + existing).toMutableList()
        hasMore[threadId] = page.hasMore ?: false
    }

    fun merge(page: ThreadPage, threadId: String) {
        val byId = LinkedHashMap<String, Message>()
        for (message in messages[threadId] ?: emptyList()) byId[message.id] = message
        for (message in page.messages) byId[message.id] = message
        messages[threadId] = byId.values.sortedWith(
            compareBy<Message> { it.at }.thenBy { it.id },
        ).toMutableList()
        page.hasMore?.let { hasMore[threadId] = it }
    }

    fun versions(of: Message, threadId: String): List<Message> {
        if (of.role != MessageRole.USER || of.kind != MessageKind.TEXT) return emptyList()
        return transcript(threadId)
            .filter { it.role == MessageRole.USER && it.kind == MessageKind.TEXT && it.parentId == of.parentId }
            .sortedWith(compareBy<Message> { it.at }.thenBy { it.id })
    }

    fun apply(streamFrame: StreamFrame) {
        apply(streamFrame.frame)
    }

    fun apply(frame: Frame) {
        when (frame) {
            is Frame.Hello -> Unit
            is Frame.MessageArrived -> {
                append(frame.message, frame.threadId)
                val index = bots.indexOfFirst { it.threadId == frame.threadId }
                if (index >= 0) bots[index] = bots[index].copy(activeLeafId = frame.message.id)
                if (frame.message.role == MessageRole.BOT && frame.message.kind == MessageKind.TEXT) {
                    clearStream(frame.threadId)
                }
            }
            is Frame.MessagePatch -> {
                val thread = messages.getOrPut(frame.threadId) { mutableListOf() }
                val index = thread.indexOfFirst { it.id == frame.message.id }
                if (index >= 0) {
                    thread[index] = frame.message
                } else {
                    append(frame.message, frame.threadId)
                }
            }
            is Frame.ThreadSwitch -> {
                val index = bots.indexOfFirst { it.threadId == frame.threadId }
                if (index >= 0) bots[index] = bots[index].copy(activeLeafId = frame.activeLeafId)
                clearStream(frame.threadId)
            }
            is Frame.BotUpdated -> {
                val index = bots.indexOfFirst { it.id == frame.bot.id }
                if (index >= 0) {
                    val previous = bots[index]
                    val replacement = frame.bot.messages
                    val merged = if (replacement != null) {
                        messages[frame.bot.threadId] = replacement.toMutableList()
                        hasMore[frame.bot.threadId] = frame.bot.hasMore ?: false
                        clearStream(previous.threadId)
                        if (previous.threadId != frame.bot.threadId) clearStream(frame.bot.threadId)
                        frame.bot.copy(messages = replacement)
                    } else {
                        frame.bot.copy(
                            messages = previous.messages,
                            activeLeafId = frame.bot.activeLeafId ?: previous.activeLeafId,
                        )
                    }
                    bots[index] = merged
                } else {
                    bots.add(frame.bot)
                    if (messages[frame.bot.threadId] == null) {
                        messages[frame.bot.threadId] = (frame.bot.messages ?: emptyList()).toMutableList()
                    }
                }
            }
            is Frame.BotDeleted -> {
                val index = bots.indexOfFirst { it.id == frame.botId }
                if (index >= 0) {
                    val threadId = bots[index].threadId
                    messages.remove(threadId)
                    hasMore.remove(threadId)
                    clearStream(threadId)
                    clearScreen(frame.botId)
                    bots.removeAt(index)
                }
            }
            is Frame.RoomUpdated -> {
                val index = rooms.indexOfFirst { it.id == frame.room.id }
                if (index >= 0) {
                    rooms[index] = frame.room.copy(messages = rooms[index].messages)
                } else {
                    rooms.add(frame.room)
                    if (messages[frame.room.threadId] == null) {
                        messages[frame.room.threadId] = (frame.room.messages ?: emptyList()).toMutableList()
                    }
                }
            }
            is Frame.RoomDeleted -> {
                val index = rooms.indexOfFirst { it.id == frame.groupId }
                if (index >= 0) {
                    val threadId = rooms[index].threadId
                    messages.remove(threadId)
                    hasMore.remove(threadId)
                    clearStream(threadId)
                    rooms.removeAt(index)
                }
            }
            is Frame.Notify -> {
                notifications.add(frame.notification)
                if (notifications.size > 100) {
                    notifications = notifications.takeLast(100).toMutableList()
                }
            }
            is Frame.Runtime -> applyRuntime(frame.event)
            is Frame.Screen -> screens[frame.botId] = ScreenFrame(frame.png, frame.mime)
            is Frame.Computer, Frame.Config, is Frame.Unknown -> Unit
        }
    }

    private fun applyRuntime(event: RuntimeEvent) {
        when (event.type) {
            "content.delta" -> {
                val delta = event.delta ?: return
                if (delta.isEmpty()) return
                when (event.streamKind) {
                    "assistant_text" -> streaming[event.threadId] = (streaming[event.threadId] ?: "") + delta
                    "reasoning_text" -> reasoning[event.threadId] = (reasoning[event.threadId] ?: "") + delta
                }
            }
            "turn.completed", "turn.failed", "turn.aborted" -> clearStream(event.threadId)
        }
    }

    fun clearScreen(botId: String) {
        screens.remove(botId)
    }

    fun clearStream(threadId: String) {
        streaming.remove(threadId)
        reasoning.remove(threadId)
    }

    private fun append(message: Message, threadId: String) {
        val thread = messages.getOrPut(threadId) { mutableListOf() }
        val index = thread.indexOfFirst { it.id == message.id }
        if (index >= 0) {
            thread[index] = message
        } else {
            thread.add(message)
        }
    }

    fun resetCursor(cursor: String) {
        this.cursor = cursor
    }

    fun advance(seq: Int?) {
        if (seq == null) return
        val current = cursor ?: return
        val streamId = current.substringBefore(':')
        cursor = "$streamId:$seq"
    }
}
