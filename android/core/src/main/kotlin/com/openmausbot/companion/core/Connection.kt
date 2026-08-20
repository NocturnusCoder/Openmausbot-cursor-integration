package com.openmausbot.companion.core

import java.util.UUID
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl

/**
 * Where a companion connects, and with what. The token is *not* held here —
 * it lives in encrypted storage and is handed to the client at construction,
 * so a [Connection] can be written to disk without writing a credential.
 */
@Serializable
data class Connection(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var host: String,
    var port: Int,
    /**
     * Every other address the computer answered on at pairing time, best
     * first. Optional so connections saved before fallbacks existed still
     * decode; read through [orderedHosts], which is never empty.
     */
    var hosts: List<String>? = null,
) {
    init {
        host = urlHost(host)
    }

    /**
     * The representation a URL host accepts for a literal IPv6 address.
     * It adds brackets exactly once and leaves DNS/IPv4 names alone.
     *
     * A scope zone on a link-local IPv6 address is retained. An interface
     * zone on anything else is dropped: NSD/Bonjour often prints a resolved
     * IPv4 as `192.168.1.3%wlan0`, which is not a legal URL host.
     */
    companion object {
        const val DEFAULT_PORT = 8810

        fun urlHost(host: String): String {
            var bare = if (host.startsWith("[") && host.endsWith("]")) {
                host.substring(1, host.length - 1)
            } else {
                host
            }
            if (bare.contains(':')) return "[$bare]"
            val zone = bare.indexOf('%')
            if (zone >= 0) bare = bare.substring(0, zone)
            return bare
        }

        /**
         * Parse a manually entered companion address. A bare IPv6 literal uses
         * the default port; an explicit IPv6 port must use `[address]:port`.
         */
        fun parse(text: String, defaultPort: Int = DEFAULT_PORT): Connection? {
            var trimmed = text.trim()
            for (prefix in listOf("http://", "https://")) {
                if (trimmed.lowercase().startsWith(prefix)) {
                    trimmed = trimmed.substring(prefix.length)
                    break
                }
            }
            while (trimmed.endsWith('/')) trimmed = trimmed.dropLast(1)
            if (trimmed.isEmpty()) return null

            var host = trimmed
            var port = defaultPort
            if (trimmed.startsWith("[")) {
                val close = trimmed.indexOf(']')
                if (close < 0) return null
                host = trimmed.substring(1, close)
                val rest = trimmed.substring(close + 1)
                if (rest.isNotEmpty()) {
                    if (!rest.startsWith(":")) return null
                    port = rest.substring(1).toIntOrNull() ?: return null
                }
            } else {
                val colonCount = trimmed.count { it == ':' }
                if (colonCount == 1) {
                    val colon = trimmed.lastIndexOf(':')
                    host = trimmed.substring(0, colon)
                    port = trimmed.substring(colon + 1).toIntOrNull() ?: return null
                }
            }

            if (host.isEmpty()) return null
            if (host.any { it.isWhitespace() || it in "/?#[]" }) return null
            if (port !in 1..65535) return null
            return Connection(name = host, host = host, port = port)
        }
    }

    /**
     * Plain HTTP, and that is a real limitation rather than an oversight.
     * Tailscale encrypts the path; LAN is trusted-network-only. See
     * `docs/ios-companion.md`.
     *
     * [urlString] is the canonical form, including a percent-encoded IPv6
     * zone id. OkHttp's [HttpUrl] cannot represent that zone, so [baseUrl]
     * strips it before dialing.
     */
    val urlString: String
        get() {
            val normalized = urlHost(host)
            val encoded = if (normalized.contains('%')) normalized.replace("%", "%25") else normalized
            return "http://$encoded:$port"
        }

    val baseUrl: HttpUrl?
        get() {
            val normalized = urlHost(host)
            var unbracketed = if (normalized.startsWith("[") && normalized.endsWith("]")) {
                normalized.substring(1, normalized.length - 1)
            } else {
                normalized
            }
            if (':' in unbracketed && '%' in unbracketed) {
                unbracketed = unbracketed.substringBefore('%')
            }
            return try {
                HttpUrl.Builder()
                    .scheme("http")
                    .host(unbracketed)
                    .port(port)
                    .build()
            } catch (_: IllegalArgumentException) {
                null
            }
        }

    /**
     * Every host this connection may dial, best first and never empty: the
     * stored [host] leads, then the pairing-time fallbacks, deduplicated
     * after the same normalization dialing applies.
     */
    val orderedHosts: List<String>
        get() {
            val seen = linkedSetOf<String>()
            val out = mutableListOf<String>()
            for (candidate in listOf(host) + (hosts ?: emptyList())) {
                val normalized = urlHost(candidate)
                if (seen.add(normalized)) out.add(normalized)
            }
            return out
        }

    /** A copy dialing [candidate] — same pairing, same port, different address. */
    fun dialing(candidate: String): Connection = copy(host = urlHost(candidate))

    /**
     * [winner] becomes the host dialed first from now on — the one that just
     * carried traffic, or the one the user typed in by hand.
     */
    fun promote(winner: String) {
        val normalized = urlHost(winner)
        val rest = orderedHosts.filter { it != normalized }
        host = normalized
        hosts = listOf(normalized) + rest
    }
}

/**
 * A pairing window handed from the desktop to the app as a QR/deep link.
 * It contains only the address and a short-lived, single-use credential.
 */
data class PairingInvite(
    val connection: Connection,
    val credential: String,
) {
    companion object {
        private val pairToken = Regex("^omb_pair_[A-Za-z0-9_-]{43}$")
        private val sixDigits = Regex("^[0-9]{6}$")

        fun parse(url: String): PairingInvite? = parseUri(url)

        fun parseUri(raw: String): PairingInvite? {
            val uri = try {
                java.net.URI(raw)
            } catch (_: Exception) {
                return null
            }
            if (uri.scheme?.lowercase() != "openmausbot") return null
            if (uri.host?.lowercase() != "pair") return null

            val values = linkedMapOf<String, String>()
            val query = uri.rawQuery ?: return null
            for (part in query.split("&")) {
                if (part.isEmpty()) continue
                val eq = part.indexOf('=')
                val name = if (eq < 0) decode(part) else decode(part.substring(0, eq))
                val value = if (eq < 0) "" else decode(part.substring(eq + 1))
                if (values.containsKey(name)) return null
                values[name] = value
            }

            val address = values["address"] ?: return null
            val credential = credential(values) ?: return null
            val connection = Connection.parse(address) ?: return null

            values["name"]?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
                val cleaned = name.filter { ch ->
                    val ascii = ch.code <= 127
                    (!ascii && ch != '\n' && ch != '\r') || (ch.code in 32..126)
                }
                if (cleaned.isNotEmpty()) connection.name = cleaned.take(80)
            }

            values["hosts"]?.let { list ->
                val candidates = list.split(",")
                    .map { it.trim() }
                    .filter { candidate ->
                        candidate.isNotEmpty() &&
                            candidate.toByteArray(Charsets.UTF_8).size <= 253 &&
                            candidate.none { it.isWhitespace() || it in "/?#" }
                    }
                if (candidates.isNotEmpty()) connection.hosts = candidates.take(8)
            }
            return PairingInvite(connection, credential)
        }

        private fun credential(values: Map<String, String>): String? {
            values["token"]?.let { token ->
                return if (pairToken.matches(token)) token else null
            }
            val code = values["code"] ?: return null
            return if (sixDigits.matches(code)) code else null
        }

        private fun decode(value: String): String = try {
            java.net.URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}

sealed class APIError : Exception() {
    data class Status(val code: Int, val serverMessage: String?) : APIError() {
        override val message: String
            get() = serverMessage ?: when (code) {
                401 -> "This phone is not paired with that computer."
                403 -> "That can only be done on the computer itself."
                404 -> "That is no longer there."
                409 -> "The bot is busy — stop it first."
                else -> "The computer answered with an error ($code)."
            }
    }

    data class Transport(val detail: String) : APIError() {
        override val message: String get() = detail
    }

    data object BadUrl : APIError() {
        override val message: String get() = "That address doesn't look right."
    }

    val isUnauthorized: Boolean
        get() = this is Status && code == 401
}
