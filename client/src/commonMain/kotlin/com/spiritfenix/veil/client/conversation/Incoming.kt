package com.spiritfenix.veil.client.conversation

import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.crypto.DecryptionFailed
import com.spiritfenix.veil.crypto.HandshakeFailed
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.protocol.MessageDeliver

internal sealed interface Incoming {
	class Message(val plaintext: ByteArray): Incoming
	data object AlreadyRead: Incoming
	data object Unreadable: Incoming
	data object NeedsUpdate: Incoming
}

private suspend fun HistoryStore.keep(delivery: MessageDeliver, text: String?) {
	if (delivery.ephemeral) return
	append(delivery.from, StoredMessage(delivery.id, false, delivery.timestampMillis, text))
}

internal suspend fun Messenger.open(delivery: MessageDeliver, history: HistoryStore): Incoming {
	try {
		val message = receive(delivery.from, delivery.payload, delivery.ephemeral) { plaintext ->
			history.keep(delivery, plaintext.decodeToString())
		} ?: return Incoming.AlreadyRead
		return Incoming.Message(message)
	} catch (e: Exception) {
		return when (e) {
			is UnsupportedMessage -> Incoming.NeedsUpdate
			is DecryptionFailed, is HandshakeFailed, is InvalidPadding, is RatchetError -> {
				history.keep(delivery, null)
				Incoming.Unreadable
			}
			else -> throw e
		}
	}
}