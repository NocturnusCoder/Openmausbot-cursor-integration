package com.openmausbot.companion.core

/**
 * Line-oriented SSE parser. Feed it every line as it arrives; it returns
 * an event when a blank line closes the block, and null otherwise.
 *
 * The harness's stream is documented in `server/index.ts`: each frame is
 * `id: <streamId>:<seq>` followed by one `data:` line, separated by a blank
 * line, with `: keepalive` comments every 25 seconds.
 */
data class SSEEvent(
    val id: String? = null,
    val data: String,
)

class SSEParser {
    private val fields = mutableListOf<Pair<String, String>>()

    fun line(raw: String): SSEEvent? {
        val line = if (raw.endsWith("\r")) raw.dropLast(1) else raw
        if (line.isEmpty()) {
            val event = eventFrom(fields)
            fields.clear()
            return event
        }
        if (line.startsWith(":")) return null
        val colon = line.indexOf(':')
        if (colon < 0) return null
        var value = line.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        fields.add(line.substring(0, colon) to value)
        return null
    }

    fun reset() {
        fields.clear()
    }

    companion object {
        fun eventFrom(fields: List<Pair<String, String>>): SSEEvent? {
            var id: String? = null
            val dataLines = mutableListOf<String>()
            for ((name, value) in fields) {
                when (name) {
                    "data" -> dataLines.add(value)
                    "id" -> id = value
                }
            }
            if (dataLines.isEmpty()) return null
            return SSEEvent(id = id, data = dataLines.joinToString("\n"))
        }
    }
}
