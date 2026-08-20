package com.openmausbot.companion.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit

class CompanionClient(
    val connection: Connection,
    private val token: String?,
    private val http: OkHttpClient = defaultHttp,
) {
    companion object {
        private val jsonMedia = "application/json; charset=utf-8".toMediaType()
        val defaultHttp: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .cache(null)
            .build()

        val streamingHttp: OkHttpClient = defaultHttp.newBuilder()
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        suspend fun pair(
            connection: Connection,
            credential: String,
            deviceName: String,
            http: OkHttpClient = defaultHttp,
        ): PairResponse {
            val client = CompanionClient(connection, token = null, http = http)
            val key = if (credential.length == 6 && credential.all { it.isDigit() }) "code" else "credential"
            val body = buildJsonObject {
                put(key, credential)
                put("deviceName", deviceName)
            }
            return client.send(client.request("POST", "/api/pair", body = body), PairResponse.serializer())
        }
    }

    private fun request(
        method: String,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        body: JsonObject? = null,
        timeoutSeconds: Long? = 20,
    ): Request {
        val base = connection.baseUrl ?: throw APIError.BadUrl
        val builder = base.newBuilder().encodedPath(path)
        for ((name, value) in query) builder.addQueryParameter(name, value)
        val url: HttpUrl = try {
            builder.build()
        } catch (_: Exception) {
            throw APIError.BadUrl
        }
        val requestBody = when {
            method == "GET" || method == "HEAD" -> null
            body != null -> CompanionJson.encodeToString(body).toRequestBody(jsonMedia)
            else -> ByteArray(0).toRequestBody(null)
        }
        val req = Request.Builder().url(url).method(method, requestBody)
        if (token != null) req.header("Authorization", "Bearer $token")
        return req.build()
    }

    private fun <T> send(request: Request, serializer: kotlinx.serialization.DeserializationStrategy<T>): T {
        val (data, response) = perform(request)
        check(response, data)
        return try {
            CompanionJson.decodeFromString(serializer, data.decodeToString())
        } catch (error: APIError) {
            throw error
        } catch (_: Exception) {
            throw APIError.Transport("The computer sent something this app couldn't read.")
        }
    }

    private fun sendEmpty(request: Request) {
        val (data, response) = perform(request)
        check(response, data)
    }

    private fun perform(request: Request): Pair<ByteArray, Response> {
        return try {
            val response = http.newCall(request).execute()
            val bytes = response.body?.bytes() ?: ByteArray(0)
            bytes to response
        } catch (error: APIError) {
            throw error
        } catch (error: Exception) {
            throw APIError.Transport(error.message ?: error.toString()).apply { initCause(error) }
        }
    }

    internal fun check(response: Response, data: ByteArray) {
        if (response.code in 200..299) return
        val message = runCatching {
            CompanionJson.decodeFromString(APIErrorBody.serializer(), data.decodeToString()).error
        }.getOrNull()
        throw APIError.Status(response.code, message)
    }

    fun fleet(messages: Int? = 50): Fleet {
        val query = messages?.let { listOf("messages" to it.toString()) } ?: emptyList()
        return send(request("GET", "/api/bots", query = query), Fleet.serializer())
    }

    fun messages(threadId: String, before: String? = null, limit: Int = 50): ThreadPage {
        val query = mutableListOf("limit" to limit.toString())
        if (before != null) query.add("before" to before)
        return send(request("GET", "/api/threads/$threadId/messages", query = query), ThreadPage.serializer())
    }

    fun messagesAround(threadId: String, messageId: String, limit: Int = 50): ThreadPage {
        val query = listOf("limit" to limit.toString(), "around" to messageId)
        return send(request("GET", "/api/threads/$threadId/messages", query = query), ThreadPage.serializer())
    }

    fun search(query: String, limit: Int = 40): List<SearchHit> {
        val items = listOf("q" to query, "limit" to limit.toString())
        return send(request("GET", "/api/search", query = items), SearchResponse.serializer()).hits
    }

    fun export(threadId: String, format: String): TranscriptExport {
        val request = request("GET", "/api/threads/$threadId/export", query = listOf("format" to format))
        val (data, response) = perform(request)
        check(response, data)
        val fallback = "transcript.${if (format == "json") "json" else "md"}"
        val disposition = response.header("Content-Disposition").orEmpty()
        val filename = disposition.split(";")
            .map { it.trim() }
            .firstOrNull { it.lowercase().startsWith("filename=") }
            ?.substringAfter("=")
            ?.trim('"')
            ?: fallback
        return TranscriptExport(
            data = data,
            filename = filename,
            contentType = response.header("Content-Type") ?: "application/octet-stream",
        )
    }

    fun instances(): List<Instance> =
        send(request("GET", "/api/instances"), InstanceList.serializer()).instances

    fun config(): ConfigStatus =
        send(request("GET", "/api/config"), ConfigStatus.serializer())

    fun image(threadId: String, messageId: String): ByteArray {
        val (data, response) = perform(request("GET", "/api/threads/$threadId/messages/$messageId/image"))
        check(response, data)
        return data
    }

    fun createBot(): Bot =
        send(request("POST", "/api/bots", body = buildJsonObject { }), CreatedBot.serializer()).bot

    fun createRoom(name: String?, memberIds: List<String>): Room {
        val body = buildJsonObject {
            put("memberIds", kotlinx.serialization.json.JsonArray(memberIds.map { JsonPrimitive(it) }))
            if (!name.isNullOrBlank()) put("name", name)
        }
        return send(request("POST", "/api/groups", body = body), CreatedRoom.serializer()).group
    }

    fun sendToBot(text: String, botId: String) {
        sendEmpty(request("POST", "/api/bots/$botId/messages", body = buildJsonObject { put("text", text) }))
    }

    fun sendToRoom(text: String, groupId: String) {
        sendEmpty(request("POST", "/api/groups/$groupId/messages", body = buildJsonObject { put("text", text) }))
    }

    fun respond(threadId: String, requestId: String, behavior: String, message: String? = null) {
        val body = buildJsonObject {
            put("requestId", requestId)
            put("behavior", behavior)
            if (message != null) put("message", message)
        }
        sendEmpty(request("POST", "/api/threads/$threadId/respond", body = body))
    }

    fun alwaysAllow(botId: String, key: String) {
        sendEmpty(
            request(
                "POST",
                "/api/bots/$botId/always-allow",
                body = buildJsonObject { put("allowKey", key) },
            ),
        )
    }

    fun toggleReaction(threadId: String, messageId: String, emoji: String): Message =
        send(
            request(
                "POST",
                "/api/threads/$threadId/messages/$messageId/reactions",
                body = buildJsonObject { put("emoji", emoji) },
            ),
            MessageResponse.serializer(),
        ).message

    fun edit(botId: String, messageId: String, text: String) {
        sendEmpty(
            request(
                "POST",
                "/api/bots/$botId/messages/$messageId/edit",
                body = buildJsonObject { put("text", text) },
            ),
        )
    }

    fun setActiveBranch(botId: String, messageId: String): String =
        send(
            request("POST", "/api/bots/$botId/active-branch", body = buildJsonObject { put("messageId", messageId) }),
            ActiveBranchResponse.serializer(),
        ).activeLeafId

    fun createTask(botId: String, title: String? = null): Bot {
        val body = buildJsonObject {
            if (!title.isNullOrEmpty()) put("title", title)
        }
        return send(request("POST", "/api/bots/$botId/tasks", body = body), BotResponse.serializer()).bot
    }

    fun switchTask(botId: String, threadId: String): Bot =
        send(request("POST", "/api/bots/$botId/tasks/$threadId"), BotResponse.serializer()).bot

    fun renameTask(botId: String, threadId: String, title: String) {
        sendEmpty(
            request("PATCH", "/api/bots/$botId/tasks/$threadId", body = buildJsonObject { put("title", title) }),
        )
    }

    fun deleteTask(botId: String, threadId: String): Bot =
        send(request("DELETE", "/api/bots/$botId/tasks/$threadId"), BotResponse.serializer()).bot

    fun interrupt(botId: String) {
        sendEmpty(request("POST", "/api/bots/$botId/interrupt"))
    }

    fun cloudDesktop(botId: String): CloudDesktopSession =
        send(request("POST", "/api/bots/$botId/computer/join"), CloudDesktopSessionSerializer)

    fun markBotRead(botId: String) {
        sendEmpty(request("POST", "/api/bots/$botId/read"))
    }

    fun markRoomRead(roomId: String) {
        sendEmpty(request("POST", "/api/groups/$roomId/read"))
    }

    fun events(since: String?, screens: Boolean = false): Flow<StreamFrame> {
        val query = mutableListOf("screens" to if (screens) "on" else "off")
        if (since != null) query.add("since" to since)
        val request = request("GET", "/api/events", query = query).newBuilder()
            .header("Accept", "text/event-stream")
            .build()
        return flow {
            val call = streamingHttp.newCall(request)
            try {
                val response = call.execute()
                if (response.code != 200) {
                    val data = response.body?.bytes() ?: ByteArray(0)
                    check(response, data)
                }
                val source = response.body?.source() ?: return@flow
                val parser = SSEParser()
                while (currentCoroutineContext().isActive) {
                    val line = source.readUtf8Line() ?: break
                    val event = parser.line(line) ?: continue
                    val frame = runCatching {
                        CompanionJson.decodeFromString(StreamFrameSerializer, event.data)
                    }.getOrNull() ?: continue
                    emit(frame)
                }
            } catch (error: APIError) {
                throw error
            } catch (error: java.io.IOException) {
                if (!currentCoroutineContext().isActive) return@flow
                throw APIError.Transport(error.message ?: error.toString()).also {
                    // Preserve the original throwable for failover classification.
                    it.initCause(error)
                }
            } finally {
                call.cancel()
            }
        }.flowOn(Dispatchers.IO)
    }
}

fun decodeStreamFrame(json: String): StreamFrame =
    CompanionJson.decodeFromString(StreamFrameSerializer, json)
