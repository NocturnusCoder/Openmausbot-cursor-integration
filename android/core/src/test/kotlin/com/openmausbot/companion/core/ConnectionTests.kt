package com.openmausbot.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ConnectionTests {
    @Test
    fun parsesHostnamesAndPorts() {
        val implicit = Connection.parse("macbook.tailnet.ts.net")
        assertEquals("macbook.tailnet.ts.net", implicit?.host)
        assertEquals(8810, implicit?.port)

        val explicit = Connection.parse("http://192.168.1.42:9910/")
        assertEquals("192.168.1.42", explicit?.host)
        assertEquals(9910, explicit?.port)
    }

    @Test
    fun parsesIPv6WithAndWithoutAnExplicitPort() {
        val bare = Connection.parse("2001:db8::1")
        assertEquals("[2001:db8::1]", bare?.host)
        assertEquals(8810, bare?.port)
        assertEquals("http://[2001:db8::1]:8810", bare?.urlString)

        val explicit = Connection.parse("[2001:db8::1]:9910")
        assertEquals("[2001:db8::1]", explicit?.host)
        assertEquals(9910, explicit?.port)
        assertEquals("http://[2001:db8::1]:9910", explicit?.urlString)
    }

    @Test
    fun retainsTheScopeZoneOnLinkLocalIPv6() {
        val connection = Connection.parse("[fe80::1%en0]:8810")
        assertEquals("[fe80::1%en0]", connection?.host)
        assertEquals("http://[fe80::1%25en0]:8810", connection?.urlString)
    }

    @Test
    fun dropsTheInterfaceScopeFromAResolvedIPv4Address() {
        val discovered = Connection(name = "Mac", host = "192.168.1.3%en0", port = 8810)
        assertEquals("192.168.1.3", discovered.host)
        assertEquals("http://192.168.1.3:8810", discovered.urlString)
        assertEquals(
            "[fe80::1%en0]",
            Connection(name = "Mac", host = "fe80::1%en0", port = 8810).host,
        )
    }

    @Test
    fun anOlderSavedIPv6ConnectionIsNormalizedWhenUsed() {
        val saved = CompanionJson.decodeFromString(
            Connection.serializer(),
            """{"id":"saved","name":"Mac","host":"::1","port":8810}""",
        )
        assertEquals("http://[::1]:8810", saved.urlString)
    }

    @Test
    fun rejectsAmbiguousOrUnsafeAddresses() {
        assertNull(Connection.parse("host:not-a-port"))
        assertNull(Connection.parse("[::1]:not-a-port"))
        assertNull(Connection.parse("[::1]:70000"))
        assertNull(Connection.parse("host/path"))
        assertNull(Connection.parse("host name"))
    }

    @Test
    fun parsesADesktopPairingInvite() {
        val token = "omb_pair_" + "a".repeat(43)
        val url =
            "openmausbot://pair?address=macbook.tail1234.ts.net%3A8810&token=$token&code=004209&name=Milind%27s%20Mac"
        val invite = PairingInvite.parse(url) ?: return fail("expected invite")
        assertEquals("macbook.tail1234.ts.net", invite.connection.host)
        assertEquals(8810, invite.connection.port)
        assertEquals("Milind's Mac", invite.connection.name)
        assertEquals(token, invite.credential)
    }

    @Test
    fun parsesAnOlderCodeOnlyPairingInvite() {
        val url = "openmausbot://pair?address=mac.local&code=004209"
        assertEquals("004209", PairingInvite.parse(url)?.credential)
    }

    @Test
    fun carriesTheFallbackHostsFromTheInvite() {
        val url =
            "openmausbot://pair?address=macbook.tail1234.ts.net%3A8810&code=004209" +
                "&hosts=macbook.tail1234.ts.net,192.168.1.42,openmausbot-aa.local"
        val invite = PairingInvite.parse(url) ?: return fail("expected invite")
        assertEquals(
            listOf("macbook.tail1234.ts.net", "192.168.1.42", "openmausbot-aa.local"),
            invite.connection.hosts,
        )
    }

    @Test
    fun dropsUnusableFallbackHostsWithoutRefusingTheInvite() {
        val url =
            "openmausbot://pair?address=mac.local&code=004209&hosts=%20192.168.1.42%20,,bad%2Fslash,has%20space"
        val invite = PairingInvite.parse(url) ?: return fail("expected invite")
        assertEquals(listOf("192.168.1.42"), invite.connection.hosts)

        val empty = "openmausbot://pair?address=mac.local&code=004209&hosts=bad%2Fslash"
        assertNull(PairingInvite.parse(empty)?.connection?.hosts)
    }

    @Test
    fun aSavedConnectionWithoutFallbacksStillDecodes() {
        val saved = CompanionJson.decodeFromString(
            Connection.serializer(),
            """{"id":"saved","name":"Mac","host":"mac.tail1234.ts.net","port":8810}""",
        )
        assertNull(saved.hosts)
        assertEquals(listOf("mac.tail1234.ts.net"), saved.orderedHosts)
    }

    @Test
    fun aPairResponseWithAndWithoutHostsDecodes() {
        val older = CompanionJson.decodeFromString(
            PairResponse.serializer(),
            """{"token":"omb_x","device":{"id":"d","name":"p","createdAt":1,"lastSeenAt":1},"serverName":"Mac"}""",
        )
        assertNull(older.hosts)

        val newer = CompanionJson.decodeFromString(
            PairResponse.serializer(),
            """{"token":"omb_x","device":{"id":"d","name":"p","createdAt":1,"lastSeenAt":1},"serverName":"Mac","hosts":["a.ts.net","192.168.1.42"]}""",
        )
        assertEquals(listOf("a.ts.net", "192.168.1.42"), newer.hosts)
    }

    @Test
    fun rejectsAnUntrustedOrMalformedPairingInvite() {
        assertNull(PairingInvite.parse("https://example.com/pair?address=mac.local&code=123456"))
        assertNull(PairingInvite.parse("openmausbot://pair?address=mac.local&code=12345"))
        assertNull(PairingInvite.parse("openmausbot://pair?address=mac.local&token=weak"))
        assertNull(PairingInvite.parse("openmausbot://pair?address=mac.local&token=weak&code=123456"))
        assertNull(PairingInvite.parse("openmausbot://pair?address=host%2Fpath&code=123456"))
        assertNull(PairingInvite.parse("openmausbot://pair?address=one.local&address=two.local&code=123456"))
    }

    @Test
    fun acceptsOnlyAnHTTPSCloudDesktopSession() {
        val session = CompanionJson.decodeFromString(
            CloudDesktopSessionSerializer,
            """{"joinUrl":"https://desktop.example/session/fresh","state":"ready"}""",
        )
        assertEquals("https://desktop.example/session/fresh", session.url)

        for (value in listOf(
            "http://desktop.example/session",
            "javascript:alert(1)",
            "not a URL",
        )) {
            try {
                CompanionJson.decodeFromString(
                    CloudDesktopSessionSerializer,
                    """{"joinUrl":"$value"}""",
                )
                fail("expected throw for $value")
            } catch (_: Exception) {
            }
        }
    }
}
