package com.openmausbot.companion.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.Base64

@Serializable
data class OptionCard(
    val title: String = "",
    val subtitle: String = "",
    val options: List<String> = emptyList(),
    val answered: String? = null,
    val dismissed: Boolean? = null,
    val requestId: String? = null,
    val tool: String? = null,
    val held: String? = null,
    val allowKey: String? = null,
) {
    val isPending: Boolean
        get() = requestId != null && answered == null && dismissed != true

    val isPermission: Boolean
        get() = tool != null
}

@Serializable
data class ToolActivity(
    val name: String = "",
    val ok: Boolean? = null,
    val spoken: String? = null,
    val setup: Boolean? = null,
)

@Serializable
data class Sender(
    val botId: String = "",
    val name: String = "",
    val color: String = "",
)

@Serializable
data class Reaction(
    val emoji: String = "",
    val by: String = "",
)

@Serializable
data class CommChip(
    val groupId: String = "",
    val withBotId: String = "",
    val withName: String = "",
    val withColor: String = "",
)

@Serializable(with = MessageKindSerializer::class)
enum class MessageKind {
    TEXT, OPTIONS, ACTIVITY, SCREEN, UNKNOWN;

    val wire: String
        get() = when (this) {
            TEXT -> "text"
            OPTIONS -> "options"
            ACTIVITY -> "activity"
            SCREEN -> "screen"
            UNKNOWN -> "unknown"
        }

    companion object {
        fun fromWire(raw: String): MessageKind = when (raw) {
            "text" -> TEXT
            "options" -> OPTIONS
            "activity" -> ACTIVITY
            "screen" -> SCREEN
            else -> UNKNOWN
        }
    }
}

object MessageKindSerializer : KSerializer<MessageKind> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("MessageKind", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: MessageKind) {
        encoder.encodeString(value.wire)
    }

    override fun deserialize(decoder: Decoder): MessageKind =
        MessageKind.fromWire(decoder.decodeString())
}

@Serializable(with = MessageRoleSerializer::class)
enum class MessageRole {
    BOT, USER;

    val wire: String
        get() = when (this) {
            BOT -> "bot"
            USER -> "user"
        }

    companion object {
        fun fromWire(raw: String): MessageRole = when (raw) {
            "user" -> USER
            else -> BOT
        }
    }
}

object MessageRoleSerializer : KSerializer<MessageRole> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("MessageRole", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: MessageRole) {
        encoder.encodeString(value.wire)
    }

    override fun deserialize(decoder: Decoder): MessageRole =
        MessageRole.fromWire(decoder.decodeString())
}

@Serializable
data class Message(
    val id: String,
    val role: MessageRole,
    val kind: MessageKind,
    val at: Double,
    val text: String? = null,
    val card: OptionCard? = null,
    val tool: ToolActivity? = null,
    val parentId: String? = null,
    val from: Sender? = null,
    val reactions: List<Reaction>? = null,
    val comm: CommChip? = null,
    val hasImage: Boolean? = null,
    val png: String? = null,
    val mime: String? = null,
)

@Serializable
data class ModelSelection(
    val instanceId: String = "",
    val model: String = "",
)

@Serializable
data class BotTask(
    val threadId: String = "",
    val title: String = "",
    val createdAt: Double = 0.0,
)

@Serializable
data class Bot(
    val id: String,
    val threadId: String,
    val name: String = "",
    val title: String = "",
    val description: String = "",
    val notifications: Boolean = true,
    val color: String = "",
    val unread: Boolean = false,
    val modelSelection: ModelSelection = ModelSelection(),
    val createdAt: Double = 0.0,
    val busy: Boolean? = null,
    val pinned: Boolean? = null,
    val hidden: Boolean? = null,
    val chiefOfStaff: Boolean? = null,
    val autoApprove: Boolean? = null,
    val alwaysAllow: List<String>? = null,
    val computer: String? = null,
    val cloudBackend: String? = null,
    val speakReplies: Boolean? = null,
    val voice: String? = null,
    val mascotExpression: String? = null,
    val tasks: List<BotTask>? = null,
    val messages: List<Message>? = null,
    val activeLeafId: String? = null,
    val hasMore: Boolean? = null,
)

@Serializable
data class GroupResponder(
    val kind: String = "",
    val botId: String? = null,
)

@Serializable
data class Room(
    val id: String,
    val threadId: String,
    val name: String = "",
    val memberIds: List<String> = emptyList(),
    val defaultResponder: GroupResponder = GroupResponder(),
    val bulletin: String = "",
    val unread: Boolean = false,
    val createdAt: Double = 0.0,
    val dm: Boolean? = null,
    val busyBotId: String? = null,
    val messages: List<Message>? = null,
    val hasMore: Boolean? = null,
)

@Serializable(with = FleetSerializer::class)
data class Fleet(
    val bots: List<Bot> = emptyList(),
    val groups: List<Room> = emptyList(),
)

object FleetSerializer : KSerializer<Fleet> {
    override val descriptor: SerialDescriptor = kotlinx.serialization.descriptors.buildClassSerialDescriptor("Fleet") {
        element("bots", ListSerializer(Bot.serializer()).descriptor)
        element("groups", ListSerializer(Room.serializer()).descriptor)
    }

    override fun serialize(encoder: Encoder, value: Fleet) {
        val json = encoder as? kotlinx.serialization.json.JsonEncoder
            ?: throw SerializationException("Fleet can only be encoded as JSON")
        val obj = kotlinx.serialization.json.buildJsonObject {
            put("bots", json.json.parseToJsonElement(json.json.encodeToString(ListSerializer(Bot.serializer()), value.bots)))
            put("groups", json.json.parseToJsonElement(json.json.encodeToString(ListSerializer(Room.serializer()), value.groups)))
        }
        json.encodeJsonElement(obj)
    }

    override fun deserialize(decoder: Decoder): Fleet {
        val json = decoder as? JsonDecoder ?: throw SerializationException("Fleet can only be decoded from JSON")
        val obj = json.decodeJsonElement().jsonObject
        fun <T> lossy(key: String, serializer: KSerializer<T>): List<T> {
            val array = obj[key]?.jsonArray ?: return emptyList()
            return array.mapNotNull { element ->
                runCatching { json.json.decodeFromJsonElement(serializer, element) }.getOrNull()
            }
        }
        return Fleet(
            bots = lossy("bots", Bot.serializer()),
            groups = lossy("groups", Room.serializer()),
        )
    }
}

@Serializable
data class ThreadPage(
    val messages: List<Message> = emptyList(),
    val hasMore: Boolean? = null,
)

@Serializable
data class SearchHit(
    val threadId: String,
    val messageId: String,
    val at: Double = 0.0,
    val role: MessageRole = MessageRole.BOT,
    val kind: MessageKind = MessageKind.TEXT,
    val snippet: String = "",
    val matchStart: Int = 0,
    val matchLength: Int = 0,
    val botId: String? = null,
    val groupId: String? = null,
    val name: String = "",
    val task: String? = null,
    val onActivePath: Boolean = false,
) {
    val id: String get() = "$threadId:$messageId"
}

data class TranscriptExport(
    val data: ByteArray,
    val filename: String,
    val contentType: String,
)

@Serializable
data class PairedDevice(
    val id: String,
    val name: String = "",
    val createdAt: Double = 0.0,
    val lastSeenAt: Double = 0.0,
)

@Serializable
data class PairResponse(
    val token: String,
    val device: PairedDevice,
    val serverName: String = "",
    val hosts: List<String>? = null,
)

@Serializable(with = CloudDesktopSessionSerializer::class)
data class CloudDesktopSession(val url: String)

object CloudDesktopSessionSerializer : KSerializer<CloudDesktopSession> {
    override val descriptor: SerialDescriptor =
        kotlinx.serialization.descriptors.buildClassSerialDescriptor("CloudDesktopSession") {
            element("joinUrl", PrimitiveSerialDescriptor("joinUrl", PrimitiveKind.STRING))
        }

    override fun serialize(encoder: Encoder, value: CloudDesktopSession) {
        throw SerializationException("Cloud desktop URLs are not persisted")
    }

    override fun deserialize(decoder: Decoder): CloudDesktopSession {
        val json = decoder as? JsonDecoder ?: throw SerializationException("JSON only")
        val obj = json.decodeJsonElement().jsonObject
        val raw = obj["joinUrl"]?.let {
            json.json.decodeFromJsonElement(String.serializer(), it)
        } ?: throw SerializationException("missing joinUrl")
        val parsed = runCatching { java.net.URI(raw) }.getOrNull()
        if (parsed == null || parsed.scheme?.lowercase() != "https" || parsed.host.isNullOrEmpty()) {
            throw SerializationException("Cloud desktop URL must be HTTPS")
        }
        return CloudDesktopSession(raw)
    }
}

@Serializable
data class ProviderSnapshot(
    val state: String = "",
    val reason: String? = null,
    val authenticated: Boolean? = null,
    val version: String? = null,
) {
    val isAvailable: Boolean get() = state == "available"
}

@Serializable
data class ModelOption(
    val id: String,
    val label: String = "",
)

@Serializable
data class ModelCatalog(
    @SerialName("default") val defaultId: String = "",
    val options: List<ModelOption> = emptyList(),
)

@Serializable
data class Instance(
    val instanceId: String,
    val driverKind: String = "",
    val displayName: String? = null,
    val snapshot: ProviderSnapshot = ProviderSnapshot(),
    val models: ModelCatalog = ModelCatalog(),
)

@Serializable
data class InstanceList(
    val instances: List<Instance> = emptyList(),
)

@Serializable
data class ConfigFlag(
    val configured: Boolean = false,
    val apiKeyConfigured: Boolean? = null,
    val ready: Boolean? = null,
    val voice: String? = null,
)

@Serializable
data class Profile(
    val name: String = "",
    val email: String = "",
)

@Serializable
data class ConfigStatus(
    val composio: ConfigFlag? = null,
    val box: ConfigFlag? = null,
    val tts: ConfigFlag? = null,
    val profile: Profile? = null,
)

@Serializable
data class APIErrorBody(
    val error: String = "",
)

data class ScreenFrame(
    val png: String,
    val mime: String,
) {
    val data: ByteArray?
        get() = runCatching { Base64.getDecoder().decode(png) }.getOrNull()
}

@Serializable
internal data class CreatedBot(val bot: Bot)

@Serializable
internal data class CreatedRoom(val group: Room)

@Serializable
internal data class SearchResponse(val hits: List<SearchHit> = emptyList())

@Serializable
internal data class MessageResponse(val message: Message)

@Serializable
internal data class ActiveBranchResponse(val activeLeafId: String)

@Serializable
internal data class BotResponse(val bot: Bot)
