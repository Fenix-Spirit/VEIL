package com.spiritfenix.veil.server.relay

import java.time.Instant
import kotlin.uuid.Uuid

interface MessageQueue {
	/**
	 * Returns EnqueueResult.DUPLICATE if the message was a duplicate, same (recipientId, id), or EnqueueResult.FULL when the recipient already has maxPerRecipient queued.
	 * @see EnqueueResult
	 */
	suspend fun enqueue(message: QueuedMessage): EnqueueResult

	/**
	 * Returns a list of pending messages for the recipient, oldest first.
	 */
	suspend fun pending(recipientId: Uuid): List<QueuedMessage>

	/**
	 * Deletes the message from the queue.
	 *
	 * Returns true if the message existed and was deleted, false otherwise.
	 */
	suspend fun acknowledge(recipientId: Uuid, messageId: Uuid): Boolean

	/**
	 * removes every message received strictly before the cutoff and returns them, so the caller can tell the senders they expired.
	 */
	suspend fun purgeOlderThan(cutoff: Instant): List<QueuedMessage>
}