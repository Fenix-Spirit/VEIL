package com.spiritfenix.veil.server.relay

import com.spiritfenix.veil.protocol.Payload
import java.time.Instant
import kotlin.uuid.Uuid

data class QueuedMessage(
	val id: Uuid,
	val senderId: Uuid,
	val recipientId: Uuid,
	val payload: Payload,
	val receivedAt: Instant,
) {
	override fun toString(): String {
		return "QueuedMessage(id=$id, receivedAt=$receivedAt)"
	}
}