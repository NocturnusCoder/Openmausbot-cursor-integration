package com.openmausbot.companion

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openmausbot.companion.core.APIError
import com.openmausbot.companion.core.Bot
import com.openmausbot.companion.core.CandidateRotation
import com.openmausbot.companion.core.CompanionClient
import com.openmausbot.companion.core.CompanionJson
import com.openmausbot.companion.core.CompanionState
import com.openmausbot.companion.core.Connection
import com.openmausbot.companion.core.ConnectionAdvice
import com.openmausbot.companion.core.Frame
import com.openmausbot.companion.core.OptionCard
import com.openmausbot.companion.core.PairingInvite
import com.openmausbot.companion.core.Room
import com.openmausbot.companion.core.SearchHit
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

class Session(application: Application) : AndroidViewModel(application) {
    enum class Status {
        UNPAIRED, CONNECTING, LIVE, UNAUTHORIZED, OFFLINE
    }

    data class Snapshot(
        val state: CompanionState = CompanionState(),
        val connection: Connection? = null,
        val status: Status = Status.UNPAIRED,
        val statusDetail: String? = null,
        val actionError: String? = null,
        val pairingInvite: PairingInvite? = null,
        val generation: Int = 0,
    )

    private val tokens = TokenStore(application)
    private val prefs = application.getSharedPreferences("companion", Context.MODE_PRIVATE)

    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private var client: CompanionClient? = null
    private var token: String? = null
    private var rotation = CandidateRotation(emptyList())
    private var streamJob: Job? = null
    private var streamGeneration = 0
    private var reconnectDelay = 0L
    private var screenWatchers = 0

    val deviceName: String
        get() {
            val manufacturer = android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
            return "$manufacturer ${android.os.Build.MODEL}"
        }

    init {
        restore()
    }

    private fun restore() {
        val raw = prefs.getString(CONNECTION_KEY, null) ?: return
        val saved = runCatching { CompanionJson.decodeFromString(Connection.serializer(), raw) }.getOrNull() ?: return
        val stored = tokens.token(saved.id) ?: return
        token = stored
        rotation = CandidateRotation(saved.orderedHosts)
        client = CompanionClient(saved, stored)
        _snapshot.update { it.copy(connection = saved, status = Status.CONNECTING) }
    }

    fun pair(connection: Connection, credential: String, deviceName: String) {
        viewModelScope.launch {
            try {
                val paired = withContext(Dispatchers.IO) {
                    CompanionClient.pair(connection, credential, deviceName)
                }
                var stored = connection
                if (paired.serverName.isNotEmpty()) stored.name = paired.serverName
                if (!paired.hosts.isNullOrEmpty()) stored.hosts = paired.hosts
                stored.promote(stored.host)
                tokens.save(paired.token, stored.id)
                prefs.edit().putString(CONNECTION_KEY, CompanionJson.encodeToString(stored)).apply()
                token = paired.token
                rotation = CandidateRotation(stored.orderedHosts)
                client = CompanionClient(stored, paired.token)
                _snapshot.update {
                    it.copy(
                        connection = stored,
                        state = CompanionState(),
                        pairingInvite = null,
                        status = Status.CONNECTING,
                        actionError = null,
                    )
                }
                connect()
            } catch (error: Exception) {
                _snapshot.update { it.copy(actionError = error.message) }
            }
        }
    }

    fun receivePairingUrl(url: String) {
        val current = _snapshot.value
        if (current.status != Status.UNPAIRED) {
            _snapshot.update {
                it.copy(actionError = "This phone is already paired. Unpair it in Settings before connecting it to another computer.")
            }
            return
        }
        val invite = PairingInvite.parse(url)
        if (invite == null) {
            _snapshot.update { it.copy(actionError = "That pairing invitation is not valid. Start pairing again on your computer.") }
            return
        }
        _snapshot.update { it.copy(pairingInvite = invite) }
    }

    fun consumePairingInvite() {
        _snapshot.update { it.copy(pairingInvite = null) }
    }

    fun signOut() {
        streamJob?.cancel()
        streamJob = null
        _snapshot.value.connection?.id?.let { tokens.remove(it) }
        prefs.edit().remove(CONNECTION_KEY).apply()
        client = null
        token = null
        rotation = CandidateRotation(emptyList())
        _snapshot.value = Snapshot()
    }

    fun connect() {
        if (client == null || streamJob != null) return
        reconnectDelay = 0
        streamGeneration += 1
        val generation = streamGeneration
        streamJob = viewModelScope.launch {
            runStream()
            if (streamGeneration == generation) streamJob = null
        }
    }

    fun disconnect() {
        streamJob?.cancel()
        streamJob = null
    }

    fun refresh() {
        restartStream()
        connect()
    }

    fun watchScreen() {
        screenWatchers += 1
        if (screenWatchers == 1) restartStream()
    }

    fun stopWatchingScreen(botId: String) {
        screenWatchers = maxOf(0, screenWatchers - 1)
        if (screenWatchers == 0) {
            _snapshot.update {
                it.state.clearScreen(botId)
                it.copy(generation = it.generation + 1)
            }
            restartStream()
        }
    }

    private fun restartStream() {
        if (streamJob == null) return
        streamJob?.cancel()
        streamJob = null
        connect()
    }

    private suspend fun runStream() {
        while (viewModelScope.isActive) {
            val client = client ?: return
            _snapshot.update { it.copy(status = Status.CONNECTING) }
            Log.i(TAG, "opening stream cursor=${_snapshot.value.state.cursor}")
            try {
                client.events(since = _snapshot.value.state.cursor, screens = screenWatchers > 0)
                    .collect { frame ->
                        reconnectDelay = 0
                        val hello = frame.frame as? Frame.Hello
                        if (hello != null) {
                            if (!hello.resumed) {
                                hydrate(client)
                                _snapshot.value.state.resetCursor(hello.cursor)
                            }
                            _snapshot.update { it.copy(status = Status.LIVE, statusDetail = null, generation = it.generation + 1) }
                            promoteWorkingHost()
                            return@collect
                        }
                        _snapshot.update {
                            it.state.apply(frame)
                            it.state.advance(frame.seq)
                            it.copy(generation = it.generation + 1)
                        }
                    }
                _snapshot.update { it.copy(status = Status.OFFLINE, statusDetail = "Lost the connection.") }
            } catch (error: CancellationException) {
                throw error
            } catch (error: APIError) {
                if (error.isUnauthorized) {
                    _snapshot.update { it.copy(status = Status.UNAUTHORIZED) }
                    return
                }
                _snapshot.update { it.copy(status = Status.OFFLINE, statusDetail = failureMessage(error)) }
            } catch (error: Exception) {
                _snapshot.update { it.copy(status = Status.OFFLINE, statusDetail = failureMessage(error)) }
            }
            reconnectDelay = if (reconnectDelay == 0L) 1_000L else minOf(reconnectDelay * 2, 15_000L)
            delay(reconnectDelay)
        }
    }

    private suspend fun hydrate(client: CompanionClient) {
        val fleet = withContext(Dispatchers.IO) { client.fleet(messages = 50) }
        _snapshot.update {
            it.state.hydrate(fleet)
            it.copy(generation = it.generation + 1)
        }
    }

    private fun failureMessage(error: Throwable): String {
        val connection = _snapshot.value.connection ?: return error.message ?: "Could not reach your computer."
        val root = generateSequence(error) { it.cause }.firstOrNull { it !is APIError } ?: error
        val kind = ConnectionAdvice.classify(root)
        val failed = rotation.current.ifEmpty { connection.host }
        var next: String? = null
        if (ConnectionAdvice.shouldTryAnotherHost(kind) && rotation.count > 1) {
            val candidate = rotation.advance()
            token?.let { token ->
                client = CompanionClient(connection.dialing(candidate), token)
            }
            next = candidate
        }
        return ConnectionAdvice.message(kind, failed, connection.port, next, error.message)
    }

    private fun promoteWorkingHost() {
        val winner = rotation.current
        val updated = _snapshot.value.connection ?: return
        if (winner.isEmpty() || updated.host == Connection.urlHost(winner)) return
        updated.promote(winner)
        prefs.edit().putString(CONNECTION_KEY, CompanionJson.encodeToString(updated)).apply()
        _snapshot.update { it.copy(connection = updated) }
    }

    fun updateAddress(text: String): Boolean {
        val parsed = Connection.parse(text) ?: return false
        val updated = _snapshot.value.connection ?: return false
        updated.port = parsed.port
        updated.promote(parsed.host)
        prefs.edit().putString(CONNECTION_KEY, CompanionJson.encodeToString(updated)).apply()
        rotation = CandidateRotation(updated.orderedHosts)
        token?.let { client = CompanionClient(updated, it) }
        _snapshot.update { it.copy(connection = updated) }
        restartStream()
        connect()
        return true
    }

    fun send(text: String, chat: Chat) {
        perform {
            when (chat) {
                is Chat.BotChat -> it.sendToBot(text, chat.bot.id)
                is Chat.RoomChat -> it.sendToRoom(text, chat.room.id)
            }
        }
    }

    fun answer(threadId: String, card: OptionCard, choice: String) {
        val requestId = card.requestId ?: return
        perform {
            if (card.isPermission) {
                it.respond(threadId, requestId, if (choice.equals("Allow", ignoreCase = true)) "allow" else "deny")
            } else {
                it.respond(threadId, requestId, "answer", choice)
            }
        }
    }

    fun alwaysAllow(bot: Bot, card: OptionCard) {
        val key = card.allowKey ?: return
        perform { it.alwaysAllow(bot.id, key) }
    }

    fun createBot(onCreated: (Bot) -> Unit) {
        viewModelScope.launch {
            val client = client ?: return@launch
            try {
                val bot = withContext(Dispatchers.IO) { client.createBot() }
                _snapshot.update {
                    it.state.apply(Frame.BotUpdated(bot))
                    it.copy(generation = it.generation + 1)
                }
                onCreated(bot)
            } catch (error: Exception) {
                _snapshot.update { it.copy(actionError = error.message) }
            }
        }
    }

    fun createRoom(name: String?, memberIds: List<String>, onCreated: (Room) -> Unit) {
        viewModelScope.launch {
            val client = client ?: return@launch
            try {
                val room = withContext(Dispatchers.IO) { client.createRoom(name, memberIds) }
                _snapshot.update {
                    it.state.apply(Frame.RoomUpdated(room))
                    it.copy(generation = it.generation + 1)
                }
                onCreated(room)
            } catch (error: Exception) {
                _snapshot.update { it.copy(actionError = error.message) }
            }
        }
    }

    fun interrupt(bot: Bot) {
        perform { it.interrupt(bot.id) }
    }

    fun markRead(chat: Chat) {
        perform {
            when (chat) {
                is Chat.BotChat -> it.markBotRead(chat.bot.id)
                is Chat.RoomChat -> it.markRoomRead(chat.room.id)
            }
        }
    }

    fun loadOlder(threadId: String) {
        viewModelScope.launch {
            val client = client ?: return@launch
            val oldest = _snapshot.value.state.transcript(threadId).firstOrNull()?.id ?: return@launch
            try {
                val page = withContext(Dispatchers.IO) { client.messages(threadId, before = oldest) }
                _snapshot.update {
                    it.state.prepend(page, threadId)
                    it.copy(generation = it.generation + 1)
                }
            } catch (error: Exception) {
                _snapshot.update { it.copy(actionError = error.message) }
            }
        }
    }

    fun search(query: String, onResult: (List<SearchHit>) -> Unit) {
        viewModelScope.launch {
            val client = client ?: return@launch
            try {
                onResult(withContext(Dispatchers.IO) { client.search(query) })
            } catch (_: Exception) {
                onResult(emptyList())
            }
        }
    }

    fun imageUrl(threadId: String, messageId: String): String? {
        val connection = _snapshot.value.connection ?: return null
        val token = token ?: return null
        val encodedThread = URLEncoder.encode(threadId, Charsets.UTF_8)
        val encodedMessage = URLEncoder.encode(messageId, Charsets.UTF_8)
        return "${connection.urlString}/api/threads/$encodedThread/messages/$encodedMessage/image"
    }

    fun fetchImage(threadId: String, messageId: String, onResult: (ByteArray?) -> Unit) {
        viewModelScope.launch {
            val client = client ?: return@launch onResult(null)
            onResult(withContext(Dispatchers.IO) { runCatching { client.image(threadId, messageId) }.getOrNull() })
        }
    }

    fun cloudDesktop(bot: Bot, onResult: (String?, String?) -> Unit) {
        viewModelScope.launch {
            val client = client ?: return@launch onResult(null, "This computer is offline.")
            try {
                onResult(withContext(Dispatchers.IO) { client.cloudDesktop(bot.id).url }, null)
            } catch (error: Exception) {
                onResult(null, error.message)
            }
        }
    }

    fun clearActionError() {
        _snapshot.update { it.copy(actionError = null) }
    }

    private fun perform(block: (CompanionClient) -> Unit) {
        viewModelScope.launch {
            val client = client ?: return@launch
            try {
                withContext(Dispatchers.IO) { block(client) }
            } catch (error: APIError) {
                if (error.isUnauthorized) {
                    _snapshot.update { it.copy(status = Status.UNAUTHORIZED) }
                } else {
                    _snapshot.update { it.copy(actionError = error.message) }
                }
            } catch (error: Exception) {
                _snapshot.update { it.copy(actionError = error.message) }
            }
        }
    }

    companion object {
        private const val TAG = "OpenMausSession"
        private const val CONNECTION_KEY = "companion.connection"
    }
}
