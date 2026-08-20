package com.openmausbot.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DecodingTests {
    private fun fixture(name: String): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("Fixtures/$name.json")
            ?: error("missing fixture $name.json")
        return stream.bufferedReader().use { it.readText() }
    }

    private inline fun <reified T> decode(name: String): T =
        CompanionJson.decodeFromString(fixture(name))

    @Test
    fun decodesThePagedFleet() {
        val fleet = decode<Fleet>("bots-paged")
        assertTrue(fleet.bots.isNotEmpty())
        val bot = fleet.bots.first()
        assertTrue(bot.id.isNotEmpty())
        assertTrue(bot.threadId.isNotEmpty())
        assertTrue(bot.name.isNotEmpty())
        assertNotNull(bot.messages)

        val room = fleet.groups.first()
        assertEquals(3, room.messages?.size)
        assertEquals(true, room.hasMore)
    }

    @Test
    fun decodesTheFullFleetToo() {
        val fleet = decode<Fleet>("bots-full")
        assertTrue(fleet.bots.isNotEmpty())
        assertNull(fleet.bots.first().hasMore)
    }

    @Test
    fun decodesTheCloudBackendAndItsAbsence() {
        val json = """
        {
          "bots": [
            {
              "id":"b1","threadId":"t1","name":"Scout","title":"","description":"",
              "notifications":true,"color":"green","unread":false,
              "modelSelection":{"instanceId":"i1","model":"m1"},"createdAt":1,
              "computer":"cloud","cloudBackend":"vps"
            },
            {
              "id":"b2","threadId":"t2","name":"Rio","title":"","description":"",
              "notifications":true,"color":"blue","unread":false,
              "modelSelection":{"instanceId":"i1","model":"m1"},"createdAt":2,
              "computer":"cloud"
            }
          ],
          "groups": []
        }
        """.trimIndent()
        val fleet = CompanionJson.decodeFromString<Fleet>(json)
        assertEquals("vps", fleet.bots.first().cloudBackend)
        assertNull(fleet.bots.last().cloudBackend)
    }

    @Test
    fun oneMalformedBotDoesNotHideTheRestOfTheFleet() {
        val json = """
        {
          "bots": [
            {"id":"broken","threadId":42},
            {
              "id":"good","threadId":"t1","name":"Scout","title":"","description":"",
              "notifications":true,"color":"green","unread":false,
              "modelSelection":{"instanceId":"i1","model":"m1"},"createdAt":1
            }
          ],
          "groups": []
        }
        """.trimIndent()
        val fleet = CompanionJson.decodeFromString<Fleet>(json)
        assertEquals(listOf("good"), fleet.bots.map { it.id })
    }

    @Test
    fun neverDecodesProviderSessionCursors() {
        for (name in listOf("bots-full", "bots-paged", "sse-frames")) {
            val raw = fixture(name)
            assertFalse("$name carries provider session cursors", raw.contains("resumeCursors"))
        }
    }

    @Test
    fun decodesAThreadPage() {
        val page = decode<ThreadPage>("thread-page")
        assertEquals(2, page.messages.size)
        assertEquals(true, page.hasMore)
        val times = page.messages.map { it.at }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun decodesAnOptionsCard() {
        val message = decode<Message>("options-card")
        assertEquals(MessageKind.OPTIONS, message.kind)
        assertEquals(MessageRole.BOT, message.role)
        val card = message.card ?: return fail("missing card")
        assertTrue(card.options.isNotEmpty())
        assertFalse(card.isPending)
        assertFalse(card.isPermission)
    }

    @Test
    fun aPendingApprovalIsActionableAndAnAnsweredOneIsNot() {
        val json = """
        {
          "id": "m1", "role": "bot", "kind": "options", "at": 1786742413762,
          "card": {
            "title": "Approval needed", "subtitle": "rm -rf ./build",
            "options": ["Allow", "Deny"], "requestId": "req-1",
            "tool": "Bash", "allowKey": "Bash:rm"
          }
        }
        """.trimIndent()
        val card = CompanionJson.decodeFromString<Message>(json).card ?: return fail("missing card")
        assertTrue(card.isPending)
        assertTrue(card.isPermission)
        assertEquals("Bash:rm", card.allowKey)
        assertFalse(card.copy(answered = "Allow").isPending)
        assertFalse(card.copy(dismissed = true).isPending)
    }

    @Test
    fun decodesAMessageThatGainedAFieldWeDoNotKnow() {
        val message = CompanionJson.decodeFromString<Message>(
            """{"id":"m2","role":"user","kind":"text","at":1,"text":"hi","somethingNew":{"a":1}}""",
        )
        assertEquals("hi", message.text)
    }

    @Test
    fun decodesThePairResponse() {
        val paired = decode<PairResponse>("pair-response")
        assertTrue(paired.token.startsWith("omb_"))
        assertEquals("Ada's iPhone", paired.device.name)
        assertTrue(paired.serverName.isNotEmpty())
    }

    @Test
    fun decodesTheHarnessErrorBodies() {
        assertTrue(decode<APIErrorBody>("unauthorized").error.contains("pair"))
        assertTrue(decode<APIErrorBody>("forbidden").error.isNotEmpty())
        assertTrue(decode<APIErrorBody>("pair-rejected").error.isNotEmpty())
    }

    @Test
    fun decodesInstancesAndConfig() {
        val instances = decode<InstanceList>("instances").instances
        val instance = instances.first()
        assertTrue(instance.instanceId.isNotEmpty())
        assertTrue(instance.driverKind.isNotEmpty())

        val config = decode<ConfigStatus>("config")
        assertEquals("Ada Lovelace", config.profile?.name)
        assertEquals(false, config.box?.configured)
    }

    @Test
    fun decodesEveryCapturedFrame() {
        val frames: List<StreamFrame> = CompanionJson.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(StreamFrameSerializer),
            fixture("sse-frames"),
        )
        assertTrue(frames.isNotEmpty())
        val kinds = mutableListOf<String>()
        for (streamFrame in frames) {
            when (val frame = streamFrame.frame) {
                is Frame.Hello -> {
                    kinds.add("hello")
                    assertTrue(frame.cursor.contains(":"))
                    assertFalse(frame.resumed)
                    assertNull(streamFrame.seq)
                }
                is Frame.MessageArrived -> {
                    kinds.add("message")
                    assertTrue(frame.threadId.isNotEmpty())
                    assertTrue(frame.message.id.isNotEmpty())
                    assertNotNull(streamFrame.seq)
                }
                is Frame.BotUpdated -> {
                    kinds.add("bot")
                    assertTrue(frame.bot.id.isNotEmpty())
                    assertNull(frame.bot.messages)
                }
                is Frame.Unknown -> fail("unhandled frame kind in fixtures: ${frame.kind}")
                else -> kinds.add("other")
            }
        }
        assertTrue(kinds.contains("hello"))
        assertTrue(kinds.contains("message"))
        assertTrue(kinds.contains("bot"))
    }

    @Test
    fun anUnknownFrameKindIsAbsorbedRatherThanThrown() {
        val frame = decodeStreamFrame("""{"kind":"routine.run","run":{"id":"r1"},"seq":9}""")
        assertEquals(9, frame.seq)
        val unknown = frame.frame as? Frame.Unknown ?: return fail("expected unknown")
        assertEquals("routine.run", unknown.kind)
    }

    @Test
    fun decodesANotifyFrame() {
        val json = """
        {"kind":"notify","seq":12,"notification":{
          "kind":"approval","botId":"b1","botName":"Scout","threadId":"t1",
          "title":"Scout needs approval","body":"rm -rf ./build"}}
        """.trimIndent()
        val frame = decodeStreamFrame(json)
        val notify = frame.frame as? Frame.Notify ?: return fail("expected notify")
        assertTrue(notify.notification.isBlocking)
        assertEquals("t1", notify.notification.threadId)
        assertEquals("t1", frame.frame.relatedThreadId)
    }

    @Test
    fun anUnknownMessageKindDecodes() {
        val message = CompanionJson.decodeFromString<Message>(
            """{"id":"m1","role":"bot","kind":"webhook","at":1,"text":"Stripe fired"}""",
        )
        assertEquals(MessageKind.UNKNOWN, message.kind)
        assertEquals("Stripe fired", message.text)
    }

    @Test
    fun anUnknownRoleIsNotAttributedToYou() {
        val message = CompanionJson.decodeFromString<Message>(
            """{"id":"m1","role":"system","kind":"text","at":1,"text":"hello"}""",
        )
        assertEquals(MessageRole.BOT, message.role)
    }

    @Test
    fun oneUnknownMessageDoesNotSinkThePage() {
        val json = """
        {"messages":[
          {"id":"m1","role":"user","kind":"text","at":1,"text":"go"},
          {"id":"m2","role":"bot","kind":"something-new","at":2,"text":"working"},
          {"id":"m3","role":"bot","kind":"text","at":3,"text":"done"}
        ],"hasMore":false}
        """.trimIndent()
        val page = CompanionJson.decodeFromString<ThreadPage>(json)
        assertEquals(3, page.messages.size)
        assertEquals(listOf(MessageKind.TEXT, MessageKind.UNKNOWN, MessageKind.TEXT), page.messages.map { it.kind })
        assertEquals(listOf("m1", "m2", "m3"), page.messages.map { it.id })
    }

    @Test
    fun anUnknownMessageArrivesOverTheStream() {
        val json = """
        {"kind":"message","seq":3,"threadId":"t1",
         "message":{"id":"m9","role":"bot","kind":"routine.run","at":9,"text":"ran"}}
        """.trimIndent()
        val frame = decodeStreamFrame(json)
        val arrived = frame.frame as? Frame.MessageArrived ?: return fail("expected message")
        assertEquals("t1", arrived.threadId)
        assertEquals(MessageKind.UNKNOWN, arrived.message.kind)
        assertEquals("ran", arrived.message.text)
    }
}
