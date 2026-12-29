package com.spiritfenix.veil.client.conversation

import com.spiritfenix.veil.protocol.MessageDeliver

sealed interface MessageContent {
	data class Text(val text: String): MessageContent {
		override fun toString(): String {
			return "Text()"
		}
	}
	data object Unreadable: MessageContent
	data object NeedsUpdate: MessageContent
}

data class ReceivedMessage(
	val id: String,
	val from: String,
	val timestampMillis: Long,
	val content: MessageContent
) {
	override fun toString(): String {
		return "ReceivedMessage(id=$id, timestampMillis=$timestampMillis, content=$content)"
	}
}
internal fun Incoming.toReceived(delivery: MessageDeliver): ReceivedMessage? {
	if (delivery.ephemeral) return null
	val content = when (this) {
		is Incoming.AlreadyRead -> null
		is Incoming.Message -> MessageContent.Text(text = this.plaintext.decodeToString())
		Incoming.NeedsUpdate -> MessageContent.NeedsUpdate
		Incoming.Unreadable -> MessageContent.Unreadable
	}
	return content?.let {
		ReceivedMessage(
		id = delivery.id,
		from = delivery.from,
		timestampMillis = delivery.timestampMillis,
		content = it
		)
	}
}