package com.openmausbot.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreTests {
    private fun fleet(): Fleet {
        val stream = javaClass.classLoader!!.getResourceAsStream("Fixtures/bots-paged.json")
            ?: error("missing bots-paged.json")
        return CompanionJson.decodeFromString(stream.bufferedReader().use { it.readText() })
    }

    private fun message(id: String, at: Double = 1.0, text: String = "hello", role: MessageRole = MessageRole.USER, kind: MessageKind = MessageKind.TEXT): Message =
        Message(id = id, role = role, kind = kind, at = at, text = text)

    private fun hydrated(): CompanionState {
        val state = CompanionState()
        state.hydrate(fleet())
        return state
    }

    @Test
    fun hydrateIndexesEveryThread() {
        val state = hydrated()
        assertTrue(state.bots.isNotEmpty())
        for (bot in state.bots) {
            assertNotNull(state.messages[bot.threadId])
        }
        for (room in state.rooms) {
            assertEquals(room.messages?.size, state.transcript(room.threadId).size)
            assertEquals(room.hasMore, state.hasMore[room.threadId])
        }
    }

    @Test
    fun appendsAndPatchesInPlace() {
        val state = hydrated()
        val threadId = state.bots.first().threadId
        val before = state.transcript(threadId).size

        state.apply(Frame.MessageArrived(threadId, message("new-1")))
        assertEquals(before + 1, state.transcript(threadId).size)

        state.apply(Frame.MessagePatch(threadId, message("new-1", text = "edited")))
        assertEquals(before + 1, state.transcript(threadId).size)
        assertEquals("edited", state.transcript(threadId).last().text)
    }

    @Test
    fun aReplayedMessageDoesNotAppearTwice() {
        val state = hydrated()
        val threadId = state.bots.first().threadId
        val before = state.transcript(threadId).size
        state.apply(Frame.MessageArrived(threadId, message("dupe")))
        state.apply(Frame.MessageArrived(threadId, message("dupe")))
        assertEquals(before + 1, state.transcript(threadId).size)
    }

    @Test
    fun scrollbackPrependsWithoutDuplicating() {
        val state = CompanionState()
        state.messages["t1"] = mutableListOf(message("c"), message("d"))
        state.prepend(ThreadPage(listOf(message("a"), message("b"), message("c")), hasMore = true), "t1")
        assertEquals(listOf("a", "b", "c", "d"), state.transcript("t1").map { it.id })
        assertEquals(true, state.hasMore["t1"])
    }

    @Test
    fun searchWindowMergesAndOrdersWithoutDuplicating() {
        val state = CompanionState()
        state.messages["t1"] = mutableListOf(message("d", at = 4.0), message("e", at = 5.0))
        state.merge(
            ThreadPage(listOf(message("b", at = 2.0), message("c", at = 3.0), message("d", at = 4.0)), hasMore = true),
            "t1",
        )
        assertEquals(listOf("b", "c", "d", "e"), state.transcript("t1").map { it.id })
        assertEquals(true, state.hasMore["t1"])
    }

    @Test
    fun aBotFrameMergesRatherThanWipingTheTranscript() {
        val state = hydrated()
        var bot = state.bots.first()
        val threadId = bot.threadId
        state.apply(Frame.MessageArrived(threadId, message("keep-me")))
        val count = state.transcript(threadId).size
        bot = bot.copy(messages = null, busy = true, unread = true)
        state.apply(Frame.BotUpdated(bot))
        assertEquals(true, state.bot(bot.id)?.busy)
        assertEquals(count, state.transcript(threadId).size)
        assertNotNull(state.bot(bot.id)?.messages)
    }

    @Test
    fun aTaskSwitchReplacesTheActiveTranscript() {
        val state = hydrated()
        var bot = state.bots.first()
        val previousThread = bot.threadId
        state.apply(Frame.MessageArrived(previousThread, message("old-tail")))
        bot = bot.copy(
            threadId = "another-task",
            messages = listOf(message("new-root", text = "new task")),
            activeLeafId = "new-root",
        )
        state.apply(Frame.BotUpdated(bot))
        assertEquals("another-task", state.bot(bot.id)?.threadId)
        assertEquals(listOf("new-root"), state.transcript("another-task").map { it.id })
        assertFalse(state.transcript("another-task").any { it.id == "old-tail" })
    }

    @Test
    fun visibleTranscriptFollowsTheActiveBranch() {
        val state = hydrated()
        val bot = state.bots.first()
        val root = message("root")
        val first = message("first", at = 2.0).copy(parentId = root.id)
        val fork = message("fork", at = 3.0).copy(parentId = root.id)
        val tail = message("tail", at = 4.0).copy(parentId = fork.id)
        state.messages[bot.threadId] = mutableListOf(root, first, fork, tail)
        state.apply(Frame.ThreadSwitch(bot.threadId, tail.id))
        assertEquals(listOf("root", "fork", "tail"), state.visibleTranscript(bot.threadId).map { it.id })
    }

    @Test
    fun versionsAreUserMessagesWithTheSameParent() {
        val state = CompanionState()
        val root = message("root")
        val first = message("first", at = 2.0).copy(parentId = root.id)
        val second = message("second", at = 3.0).copy(parentId = root.id)
        val reply = message("reply", at = 4.0, role = MessageRole.BOT).copy(parentId = root.id)
        state.messages["t1"] = mutableListOf(root, second, reply, first)
        assertEquals(listOf("first", "second"), state.versions(first, "t1").map { it.id })
    }

    @Test
    fun messageAppendMovesTheLeafAndBranchSwitchClearsLiveText() {
        val state = hydrated()
        val bot = state.bots.first()
        state.apply(Frame.Runtime(RuntimeEvent("content.delta", bot.threadId, "old branch", "assistant_text")))
        state.apply(Frame.ThreadSwitch(bot.threadId, "other"))
        assertNull(state.streaming[bot.threadId])
        state.apply(Frame.MessageArrived(bot.threadId, message("latest")))
        assertEquals("latest", state.bot(bot.id)?.activeLeafId)
    }

    @Test
    fun deletingABotTakesItsTranscriptWithIt() {
        val state = hydrated()
        val bot = state.bots.first()
        state.apply(Frame.BotDeleted(bot.id))
        assertNull(state.bot(bot.id))
        assertTrue(state.transcript(bot.threadId).isEmpty())
        assertNull(state.hasMore[bot.threadId])
    }

    @Test
    fun anUnknownBotFrameAddsIt() {
        val state = CompanionState()
        val bot = hydrated().bots.first().copy(id = "brand-new", threadId = "brand-new-thread")
        state.apply(Frame.BotUpdated(bot))
        assertEquals(1, state.bots.size)
        assertNotNull(state.messages["brand-new-thread"])
    }

    @Test
    fun pendingApprovalsAreTheUnansweredOnesNewestFirst() {
        val state = hydrated()
        val firstThread = state.bots.first().threadId
        val secondThread = state.rooms.first().threadId
        fun card(id: String, at: Double, requestId: String?, answered: String? = null): Message =
            Message(
                id = id,
                role = MessageRole.BOT,
                kind = MessageKind.OPTIONS,
                at = at,
                card = OptionCard(
                    title = "Approval needed",
                    subtitle = "rm -rf ./build",
                    options = listOf("Allow", "Deny"),
                    answered = answered,
                    requestId = requestId,
                    tool = "Bash",
                    allowKey = "Bash:rm",
                ),
            )
        state.messages[firstThread] = mutableListOf(
            card("old", 1.0, "r1"),
            card("answered", 2.0, "r2", "Allow"),
            card("history", 3.0, null),
        )
        state.messages[secondThread] = mutableListOf(card("new", 9.0, "r3"))
        val pending = state.pendingApprovals
        assertEquals(listOf("new", "old"), pending.map { it.message.id })
        assertEquals(secondThread, pending.first().threadId)
    }

    @Test
    fun theCursorFollowsTheStreamAndKeepsItsStreamId() {
        val state = CompanionState()
        state.apply(Frame.Hello("abc12345:7", resumed = true))
        assertNull(state.cursor)
        state.resetCursor("abc12345:7")
        assertEquals("abc12345:7", state.cursor)
        state.advance(8)
        assertEquals("abc12345:8", state.cursor)
        state.advance(null)
        assertEquals("abc12345:8", state.cursor)
    }

    @Test
    fun advancingBeforeAnyHelloDoesNothing() {
        val state = CompanionState()
        state.advance(4)
        assertNull(state.cursor)
    }

    @Test
    fun notificationsCollectInOrder() {
        val state = CompanionState()
        val approval = NotificationFrame("approval", "b1", "Scout", "t1", "Scout needs approval", "rm -rf")
        val done = NotificationFrame("done", "b1", "Scout", "t1", "Scout finished", "pushed")
        state.apply(Frame.Notify(approval))
        state.apply(Frame.Notify(done))
        assertEquals(2, state.notifications.size)
        assertTrue(state.notifications[0].isBlocking)
        assertFalse(state.notifications[1].isBlocking)
    }

    @Test
    fun notificationsKeepOnlyARecentWindow() {
        val state = CompanionState()
        for (index in 0 until 120) {
            state.apply(Frame.Notify(NotificationFrame("done", "b1", "Scout", "t1", "Done $index", "body")))
        }
        assertEquals(100, state.notifications.size)
        assertEquals("Done 20", state.notifications.first().title)
    }

    @Test
    fun framesThisClientIgnoresAreHarmless() {
        val state = hydrated()
        val before = state.bots.size
        state.apply(Frame.Screen("b1", "AAAA", "image/png"))
        state.apply(Frame.Computer("b1", "provisioning"))
        state.apply(Frame.Config)
        state.apply(Frame.Runtime(RuntimeEvent("content.delta", "t1", "hi", "assistant_text")))
        state.apply(Frame.Unknown("routine.run"))
        assertEquals(before, state.bots.size)
    }
}

class StreamingTests {
    private fun delta(text: String, thread: String = "t1", kind: String = "assistant_text"): Frame =
        Frame.Runtime(RuntimeEvent("content.delta", thread, text, kind))

    @Test
    fun deltasAccumulateIntoLiveText() {
        val state = CompanionState()
        state.apply(delta("Hel"))
        state.apply(delta("lo, "))
        state.apply(delta("world"))
        assertEquals("Hello, world", state.streaming["t1"])
    }

    @Test
    fun reasoningIsKeptApartFromTheAnswer() {
        val state = CompanionState()
        state.apply(delta("thinking…", kind = "reasoning_text"))
        state.apply(delta("the answer"))
        assertEquals("thinking…", state.reasoning["t1"])
        assertEquals("the answer", state.streaming["t1"])
    }

    @Test
    fun anUnknownStreamKindIsDroppedRatherThanGuessedAt() {
        val state = CompanionState()
        state.apply(delta("???", kind = "some_future_kind"))
        assertNull(state.streaming["t1"])
        assertNull(state.reasoning["t1"])
    }

    @Test
    fun aSettledReplyReplacesTheLiveText() {
        val state = CompanionState()
        state.apply(delta("partial answer"))
        assertNotNull(state.streaming["t1"])
        state.apply(
            Frame.MessageArrived(
                "t1",
                Message("m1", MessageRole.BOT, MessageKind.TEXT, 1.0, "partial answer, completed"),
            ),
        )
        assertNull(state.streaming["t1"])
        assertEquals(1, state.transcript("t1").size)
    }

    @Test
    fun onlyASettledBotReplyClearsIt() {
        val state = CompanionState()
        state.apply(delta("mid-answer"))
        state.apply(Frame.MessageArrived("t1", Message("u1", MessageRole.USER, MessageKind.TEXT, 1.0, "another question")))
        state.apply(Frame.MessageArrived("t1", Message("a1", MessageRole.BOT, MessageKind.ACTIVITY, 2.0)))
        assertEquals("mid-answer", state.streaming["t1"])
    }

    @Test
    fun theTurnEndingClearsEvenWithoutASettledMessage() {
        for (ending in listOf("turn.completed", "turn.failed", "turn.aborted")) {
            val state = CompanionState()
            state.apply(delta("half a sentence"))
            state.apply(Frame.Runtime(RuntimeEvent(ending, "t1")))
            assertNull(state.streaming["t1"])
        }
    }

    @Test
    fun threadsStreamIndependently() {
        val state = CompanionState()
        state.apply(delta("for one", thread = "t1"))
        state.apply(delta("for two", thread = "t2"))
        state.apply(Frame.Runtime(RuntimeEvent("turn.completed", "t1")))
        assertNull(state.streaming["t1"])
        assertEquals("for two", state.streaming["t2"])
    }
}

class ScreenTests {
    private fun frame(png: String, bot: String = "b1"): Frame = Frame.Screen(bot, png, "image/png")

    @Test
    fun onlyTheNewestFrameIsKept() {
        val state = CompanionState()
        state.apply(frame("AAAA"))
        state.apply(frame("BBBB"))
        state.apply(frame("CCCC"))
        assertEquals("CCCC", state.screens["b1"]?.png)
        assertEquals(1, state.screens.size)
    }

    @Test
    fun botsAreTrackedSeparately() {
        val state = CompanionState()
        state.apply(frame("one", "b1"))
        state.apply(frame("two", "b2"))
        assertEquals("one", state.screens["b1"]?.png)
        assertEquals("two", state.screens["b2"]?.png)
    }

    @Test
    fun closingThePanelForgetsTheFrame() {
        val state = CompanionState()
        state.apply(frame("stale"))
        state.clearScreen("b1")
        assertNull(state.screens["b1"])
    }

    @Test
    fun badBase64DecodesToNilRatherThanCrashing() {
        val good = ScreenFrame("aGVsbG8=", "image/png")
        assertEquals("hello", good.data?.toString(Charsets.UTF_8))
        assertNull(ScreenFrame("not base64 at all!!", "image/png").data)
    }
}
