package com.openmausbot.companion.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class NotificationFrame(
    val kind: String = "",
    val botId: String = "",
    val botName: String = "",
    val threadId: String = "",
    val title: String = "",
    val body: String = "",
) {
    val isBlocking: Boolean
        get() = kind == "approval" || kind == "question"
}

@Serializable
data class RuntimeEvent(
    val type: String,
    val threadId: String,
    val delta: String? = null,
    val streamKind: String? = null,
)

sealed class Frame {
    data class Hello(val cursor: String, val resumed: Boolean) : Frame()
    data class MessageArrived(val threadId: String, val message: Message) : Frame()
    data class MessagePatch(val threadId: String, val message: Message) : Frame()
    data class ThreadSwitch(val threadId: String, val activeLeafId: String?) : Frame()
    data class BotUpdated(val bot: Bot) : Frame()
    data class BotDeleted(val botId: String) : Frame()
    data class RoomUpdated(val room: Room) : Frame()
    data class RoomDeleted(val groupId: String) : Frame()
    data class Notify(val notification: NotificationFrame) : Frame()
    data class Screen(val botId: String, val png: String, val mime: String) : Frame()
    data class Computer(val botId: String, val state: String) : Frame()
    data object Config : Frame()
    data class Runtime(val event: RuntimeEvent) : Frame()
    data class Unknown(val kind: String) : Frame()

    val relatedThreadId: String?
        get() = when (this) {
            is MessageArrived -> threadId
            is MessagePatch -> threadId
            is ThreadSwitch -> threadId
            is Notify -> notification.threadId
            is Runtime -> event.threadId
            else -> null
        }
}

data class StreamFrame(
    val frame: Frame,
    val seq: Int? = null,
)

object StreamFrameSerializer : KSerializer<StreamFrame> {
    override val descriptor: SerialDescriptor =
        kotlinx.serialization.descriptors.buildClassSerialDescriptor("StreamFrame")

    override fun serialize(encoder: Encoder, value: StreamFrame) {
        throw SerializationException("StreamFrame is decode-only")
    }

    override fun deserialize(decoder: Decoder): StreamFrame {
        val json = decoder as? JsonDecoder ?: throw SerializationException("JSON only")
        val element = json.decodeJsonElement()
        val obj = element.jsonObject
        val kind = obj["kind"]?.jsonPrimitive?.content ?: "unknown"
        val seq = obj["seq"]?.jsonPrimitive?.content?.toIntOrNull()
        val parsed = json.json

        fun <T> field(name: String, serializer: KSerializer<T>): T {
            val value = obj[name] ?: throw SerializationException("missing $name")
            return parsed.decodeFromJsonElement(serializer, value)
        }

        fun <T> optional(name: String, serializer: KSerializer<T>): T? {
            val value = obj[name] ?: return null
            return parsed.decodeFromJsonElement(serializer, value)
        }

        val frame = when (kind) {
            "hello" -> Frame.Hello(
                cursor = field("cursor", String.serializer()),
                resumed = optional("resumed", Boolean.serializer()) ?: false,
            )
            "message" -> Frame.MessageArrived(
                threadId = field("threadId", String.serializer()),
                message = field("message", Message.serializer()),
            )
            "message.patch" -> Frame.MessagePatch(
                threadId = field("threadId", String.serializer()),
                message = field("message", Message.serializer()),
            )
            "thread" -> Frame.ThreadSwitch(
                threadId = field("threadId", String.serializer()),
                activeLeafId = optional("activeLeafId", String.serializer()),
            )
            "bot" -> Frame.BotUpdated(field("bot", Bot.serializer()))
            "bot.deleted" -> Frame.BotDeleted(field("botId", String.serializer()))
            "group" -> Frame.RoomUpdated(field("group", Room.serializer()))
            "group.deleted" -> Frame.RoomDeleted(field("groupId", String.serializer()))
            "notify" -> Frame.Notify(field("notification", NotificationFrame.serializer()))
            "screen" -> Frame.Screen(
                botId = field("botId", String.serializer()),
                png = field("png", String.serializer()),
                mime = optional("mime", String.serializer()) ?: "image/png",
            )
            "computer" -> Frame.Computer(
                botId = field("botId", String.serializer()),
                state = optional("state", String.serializer()) ?: "",
            )
            "config" -> Frame.Config
            "runtime" -> Frame.Runtime(field("event", RuntimeEvent.serializer()))
            else -> Frame.Unknown(kind)
        }
        return StreamFrame(frame, seq)
    }
}
