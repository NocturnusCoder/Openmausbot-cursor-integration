package com.openmausbot.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SSETests {
    private fun events(lines: List<String>): List<SSEEvent> {
        val parser = SSEParser()
        return lines.mapNotNull { parser.line(it) }
    }

    @Test
    fun readsOneFrameTheHarnessActuallySends() {
        val parsed = events(listOf("id: 778d5d30:4", """data: {"kind":"bot","seq":4}""", ""))
        assertEquals(1, parsed.size)
        assertEquals("778d5d30:4", parsed[0].id)
        assertEquals("""{"kind":"bot","seq":4}""", parsed[0].data)
    }

    @Test
    fun swallowsKeepaliveComments() {
        assertTrue(events(listOf(": keepalive", "")).isEmpty())
        val parsed = events(listOf(": keepalive", "", "data: {}", ""))
        assertEquals(1, parsed.size)
    }

    @Test
    fun emitsNothingUntilTheBlankLineArrives() {
        val parser = SSEParser()
        assertNull(parser.line("id: s:1"))
        assertNull(parser.line("data: {}"))
        assertTrue(parser.line("") != null)
    }

    @Test
    fun joinsMultipleDataLines() {
        val parsed = events(listOf("data: {", """data: "kind": "hello"""", "data: }", ""))
        assertEquals("{\n\"kind\": \"hello\"\n}", parsed.first().data)
    }

    @Test
    fun handlesTheOptionalSpaceAndCarriageReturns() {
        assertEquals("tight", events(listOf("data:tight", "")).first().data)
        assertEquals(" padded", events(listOf("data:  padded", "")).first().data)
        assertEquals("crlf", events(listOf("data: crlf\r", "\r")).first().data)
    }

    @Test
    fun ignoresFieldsItDoesNotUseAndBlocksWithoutData() {
        assertTrue(events(listOf("event: ping", "retry: 3000", "")).isEmpty())
        assertTrue(events(listOf("", "", "")).isEmpty())
        assertTrue(events(listOf("garbage-with-no-colon", "")).isEmpty())
    }

    @Test
    fun doesNotLeakFieldsFromOneEventIntoTheNext() {
        val parser = SSEParser()
        parser.line("id: s:1")
        parser.line("data: first")
        val first = parser.line("")
        parser.line("data: second")
        val second = parser.line("")

        assertEquals("s:1", first?.id)
        assertEquals("second", second?.data)
        assertNull(second?.id)
    }

    @Test
    fun aFullStreamDecodesIntoFrames() {
        val lines = listOf(
            """data: {"kind":"hello","cursor":"abc12345:0","resumed":false}""",
            "",
            ": keepalive",
            "",
            "id: abc12345:1",
            """data: {"kind":"message","threadId":"t1","seq":1,"message":{"id":"m1","role":"user","kind":"text","at":1}}""",
            "",
        )
        val frames = events(lines).map { decodeStreamFrame(it.data) }
        assertEquals(2, frames.size)
        val hello = frames[0].frame as? Frame.Hello ?: return fail("expected hello")
        assertEquals("abc12345:0", hello.cursor)
        assertEquals(false, hello.resumed)
        if (frames[1].frame !is Frame.MessageArrived) fail("expected message")
        assertEquals(1, frames[1].seq)
    }
}
