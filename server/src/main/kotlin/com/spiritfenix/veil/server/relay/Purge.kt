package com.spiritfenix.veil.server.relay

import com.spiritfenix.veil.protocol.MessageExpired
import java.time.Duration
import java.time.Instant

val QUEUE_RETENTION: Duration = Duration.ofDays(14)

suspend fun purgeExpiredMessages(queue: MessageQueue, registry: ConnectionRegistry, now: Instant, retention: Duration): Int {
	val purged = queue.purgeOlderThan(now.minus(retention))
	for (message in purged) {
		registry.find(message.senderId)?.send(MessageExpired(message.id.toString()))
	}
	return purged.size
}