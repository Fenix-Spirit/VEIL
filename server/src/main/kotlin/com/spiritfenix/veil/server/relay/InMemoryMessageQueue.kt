package com.spiritfenix.veil.server.relay

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import kotlin.uuid.Uuid

/**
 * this should be used ONLY for development, NOT FOR PRODUCTION
 */
class InMemoryMessageQueue(private val maxPerRecipient: Int = 1000): MessageQueue {
	private val mutex = Mutex()
	private val queues = mutableMapOf<Uuid, LinkedHashMap<Uuid, QueuedMessage>>()

	override suspend fun enqueue(message: QueuedMessage): EnqueueResult = mutex.withLock {
		val drawer = queues.getOrPut(message.recipientId) { LinkedHashMap() }
		when {
			message.id in drawer -> EnqueueResult.DUPLICATE
			drawer.size >= maxPerRecipient -> EnqueueResult.FULL
			else -> {
				drawer[message.id] = message
				EnqueueResult.STORED
			}
		}
	}

	override suspend fun pending(recipientId: Uuid): List<QueuedMessage> = mutex.withLock {
		queues[recipientId]?.values?.toList()?.sortedBy { it.receivedAt } ?: emptyList()
	}

	override suspend fun acknowledge(recipientId: Uuid, messageId: Uuid): Boolean = mutex.withLock {
		val drawer = queues[recipientId] ?: return@withLock false
		drawer.remove(messageId) != null
	}

	override suspend fun purgeOlderThan(cutoff: Instant): List<QueuedMessage> = mutex.withLock {
		val purged: MutableList<QueuedMessage> = mutableListOf()
		queues.values.forEach { drawer ->
			val purgedForRecipient = drawer.values.filter { it.receivedAt < cutoff }
			purged.addAll(purgedForRecipient)
			purgedForRecipient.forEach {
				drawer.remove(it.id)
			}
		}
		return purged.toList()
	}
}