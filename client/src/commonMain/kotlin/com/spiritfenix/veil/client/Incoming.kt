package com.spiritfenix.veil.client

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

internal suspend fun Messenger.open(delivery: MessageDeliver): Incoming {
	try {
		val message = receive(delivery.from, delivery.payload, delivery.ephemeral) {} ?: return Incoming.AlreadyRead
		return Incoming.Message(message)
	} catch (e: Exception) {
		return when (e) {
			is UnsupportedMessage -> Incoming.NeedsUpdate
			is DecryptionFailed, is HandshakeFailed, is InvalidPadding, is RatchetError -> Incoming.Unreadable
			else -> throw e
		}
	}
}