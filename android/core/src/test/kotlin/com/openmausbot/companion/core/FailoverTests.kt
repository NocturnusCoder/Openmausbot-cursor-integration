package com.openmausbot.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class FailoverTests {
    @Test
    fun walksTheCandidatesInOrderAndWraps() {
        val rotation = CandidateRotation(listOf("mac.tail1234.ts.net", "192.168.1.42", "openmausbot-aa.local"))
        assertEquals("mac.tail1234.ts.net", rotation.current)
        assertEquals("192.168.1.42", rotation.advance())
        assertEquals("openmausbot-aa.local", rotation.advance())
        assertEquals("mac.tail1234.ts.net", rotation.advance())
    }

    @Test
    fun promotesTheWorkingCandidateToTheFront() {
        val rotation = CandidateRotation(listOf("mac.tail1234.ts.net", "192.168.1.42", "openmausbot-aa.local"))
        rotation.advance()
        assertEquals(listOf("192.168.1.42", "mac.tail1234.ts.net", "openmausbot-aa.local"), rotation.promoted())
    }

    @Test
    fun promotionWithoutAWalkChangesNothing() {
        val rotation = CandidateRotation(listOf("mac.tail1234.ts.net", "192.168.1.42"))
        assertEquals(listOf("mac.tail1234.ts.net", "192.168.1.42"), rotation.promoted())
    }

    @Test
    fun survivesAnEmptyCandidateList() {
        val rotation = CandidateRotation(emptyList())
        assertEquals("", rotation.current)
        assertEquals("", rotation.advance())
        assertEquals(emptyList<String>(), rotation.promoted())
    }

    @Test
    fun rotatesOnAddressFailuresAndNothingElse() {
        assertTrue(ConnectionAdvice.shouldTryAnotherHost(UnknownHostException("mac")))
        assertTrue(ConnectionAdvice.shouldTryAnotherHost(ConnectException("refused")))
        assertTrue(ConnectionAdvice.shouldTryAnotherHost(SocketTimeoutException("timeout")))
        assertTrue(ConnectionAdvice.shouldTryAnotherHost(SSLException("handshake")))
        assertFalse(ConnectionAdvice.shouldTryAnotherHost(java.io.IOException("cancelled")))
    }

    @Test
    fun unresolvedHostNamesTheTailnetPossibility() {
        val message = ConnectionAdvice.message(TransportKind.CANNOT_FIND_HOST, "mac.tail1234.ts.net", 8810)
        assertTrue(message.contains("mac.tail1234.ts.net"))
        assertTrue(message.contains("tailnet"))
        assertTrue(message.contains("retrying automatically"))
    }

    @Test
    fun refusedConnectionPointsAtTheCompanionToggle() {
        val message = ConnectionAdvice.message(TransportKind.CANNOT_CONNECT, "192.168.1.42", 8810)
        assertTrue(message.contains("port 8810"))
        assertTrue(message.contains("Settings → Companion"))
    }

    @Test
    fun timeoutBlamesTheRouteNotTheApp() {
        val message = ConnectionAdvice.message(TransportKind.TIMED_OUT, "192.168.1.42", 8810)
        assertTrue(message.contains("No route"))
        assertTrue(message.contains("firewall"))
    }

    @Test
    fun offlineSaysOffline() {
        assertTrue(
            ConnectionAdvice.message(TransportKind.OFFLINE, "x", 8810).contains("You're offline."),
        )
    }

    @Test
    fun adviceNamesTheCandidateBeingTriedNext() {
        val message = ConnectionAdvice.message(
            TransportKind.CANNOT_FIND_HOST,
            "mac.tail1234.ts.net",
            8810,
            tryingNext = "192.168.1.42",
        )
        assertTrue(message.contains("Trying 192.168.1.42 next."))
    }

    @Test
    fun orderedHostsLeadsWithTheStoredHostAndDeduplicates() {
        val connection = Connection(
            name = "Mac",
            host = "192.168.1.42",
            port = 8810,
            hosts = listOf("mac.tail1234.ts.net", "192.168.1.42", "openmausbot-aa.local"),
        )
        assertEquals(
            listOf("192.168.1.42", "mac.tail1234.ts.net", "openmausbot-aa.local"),
            connection.orderedHosts,
        )
    }

    @Test
    fun orderedHostsFallsBackToTheSingleStoredHost() {
        val connection = Connection(name = "Mac", host = "mac.tail1234.ts.net", port = 8810)
        assertEquals(listOf("mac.tail1234.ts.net"), connection.orderedHosts)
    }

    @Test
    fun dialingSwapsTheHostWithoutTouchingTheStoredOrder() {
        val connection = Connection(
            name = "Mac",
            host = "mac.tail1234.ts.net",
            port = 8810,
            hosts = listOf("mac.tail1234.ts.net", "192.168.1.42"),
        )
        val dialed = connection.dialing("192.168.1.42")
        assertEquals("192.168.1.42", dialed.host)
        assertEquals("http://192.168.1.42:8810", dialed.urlString)
        assertEquals(connection.hosts, dialed.hosts)
        assertEquals(connection.id, dialed.id)
    }

    @Test
    fun promoteReordersAndKeepsEveryCandidate() {
        var connection = Connection(
            name = "Mac",
            host = "mac.tail1234.ts.net",
            port = 8810,
            hosts = listOf("mac.tail1234.ts.net", "192.168.1.42", "openmausbot-aa.local"),
        )
        connection.promote("192.168.1.42")
        assertEquals("192.168.1.42", connection.host)
        assertEquals(
            listOf("192.168.1.42", "mac.tail1234.ts.net", "openmausbot-aa.local"),
            connection.hosts,
        )

        connection.promote("10.0.0.7")
        assertEquals("10.0.0.7", connection.hosts?.first())
        assertEquals(4, connection.hosts?.size)
    }
}
