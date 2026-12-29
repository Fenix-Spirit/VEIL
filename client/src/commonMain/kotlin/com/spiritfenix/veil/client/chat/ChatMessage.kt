package com.spiritfenix.veil.client.chat

import com.spiritfenix.veil.client.conversation.MessageContent

enum class MessageState { RECEIVED, WAITING, NOT_SENT, SENT }
data class ChatMessage(
	val id: String,
	val timestampMillis: Long,
	val content: MessageContent,
	val state: MessageState
)

internal fun StoredMessage.toChatMessage(sending: Set<String>): ChatMessage {
	val content = if (this.text != null) MessageContent.Text(this.text) else MessageContent.Unreadable
	val state = when {
		!fromMe -> MessageState.RECEIVED
		sent -> MessageState.SENT
		id in sending -> MessageState.WAITING
		else -> MessageState.NOT_SENT
	}
	return ChatMessage(id, timestampMillis, content, state)
}