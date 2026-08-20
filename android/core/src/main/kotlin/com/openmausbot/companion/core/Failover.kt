package com.openmausbot.companion.core

/**
 * Reaching the same computer at whichever of its addresses still works.
 * Both halves are pure — no sockets, no clocks — so the rules can be tested
 * without a network; Session owns when they run.
 */
class CandidateRotation(hosts: List<String>) {
    var hosts: List<String> = hosts
        private set
    private var index: Int = 0

    val current: String
        get() = hosts.getOrNull(index) ?: ""

    val count: Int get() = hosts.size

    fun advance(): String {
        if (hosts.isEmpty()) return ""
        index = (index + 1) % hosts.size
        return current
    }

    fun promoted(): List<String> {
        if (index !in hosts.indices) return hosts
        return listOf(hosts[index]) + hosts.filterIndexed { i, _ -> i != index }
    }
}

enum class TransportKind {
    CANNOT_FIND_HOST,
    CANNOT_CONNECT,
    TIMED_OUT,
    OFFLINE,
    SECURE_FAILED,
    OTHER,
}

object ConnectionAdvice {
    fun classify(error: Throwable): TransportKind {
        var current: Throwable? = error
        while (current != null) {
            when (current) {
                is java.net.UnknownHostException -> return TransportKind.CANNOT_FIND_HOST
                is java.net.ConnectException -> return TransportKind.CANNOT_CONNECT
                is java.net.SocketTimeoutException -> return TransportKind.TIMED_OUT
                is javax.net.ssl.SSLException -> return TransportKind.SECURE_FAILED
                is java.net.NoRouteToHostException -> return TransportKind.CANNOT_CONNECT
            }
            val message = current.message?.lowercase() ?: ""
            when {
                "unable to resolve host" in message || "unknown host" in message ->
                    return TransportKind.CANNOT_FIND_HOST
                "failed to connect" in message || "connection refused" in message ->
                    return TransportKind.CANNOT_CONNECT
                "timeout" in message || "timed out" in message ->
                    return TransportKind.TIMED_OUT
                "network is unreachable" in message || "software caused connection abort" in message ->
                    return TransportKind.OFFLINE
            }
            current = current.cause
        }
        return TransportKind.OTHER
    }

    fun shouldTryAnotherHost(kind: TransportKind): Boolean = when (kind) {
        TransportKind.CANNOT_FIND_HOST,
        TransportKind.CANNOT_CONNECT,
        TransportKind.TIMED_OUT,
        TransportKind.SECURE_FAILED,
        -> true
        else -> false
    }

    fun shouldTryAnotherHost(error: Throwable): Boolean = shouldTryAnotherHost(classify(error))

    fun message(
        kind: TransportKind,
        host: String,
        port: Int,
        tryingNext: String? = null,
        fallbackDetail: String? = null,
    ): String {
        val advice = when (kind) {
            TransportKind.CANNOT_FIND_HOST ->
                "\u201C$host\u201D didn't resolve. If that's a Tailscale name, this phone may not be on the tailnet."
            TransportKind.CANNOT_CONNECT ->
                "Reached your computer, but the companion isn't answering on port $port — open OpenMausBot → Settings → Companion."
            TransportKind.TIMED_OUT ->
                "No route to your computer at $host — different network, or a firewall."
            TransportKind.OFFLINE ->
                "You're offline."
            TransportKind.SECURE_FAILED,
            TransportKind.OTHER,
            -> fallbackDetail?.takeIf { it.isNotBlank() }?.let { "Could not reach $host: $it" }
                ?: "Could not reach $host."
        }
        val fallback = tryingNext?.let { " Trying $it next." } ?: ""
        return advice + fallback + " The app keeps retrying automatically."
    }
}
