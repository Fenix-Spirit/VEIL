package relay

import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.server.relay.EnqueueResult
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.QueuedMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class InMemoryMessageQueueTest {
	private val t0 = Instant.parse("2026-12-18T10:00:00Z")
	private val payload = Payload(PayloadHeader(n = 0, suite = 1), ct = "AAEC")

	private fun message(id: Uuid, recipient: Uuid, receivedAt: Instant = t0, sender: Uuid = Uuid.random()) =
		QueuedMessage(id, sender, recipient, payload, receivedAt)

	private fun uid(n: Int) = Uuid.fromLongs(0L, n.toLong())

	@Test
	fun aQueuedMessageIsPendingForItsRecipientOnly() = runTest {
		val queue = InMemoryMessageQueue()
		val alice = Uuid.random()
		val bob = Uuid.random()
		val m = message(uid(1), alice)

		assertEquals(EnqueueResult.STORED, queue.enqueue(m))

		assertEquals(listOf(m), queue.pending(alice))
		assertEquals(emptyList(), queue.pending(bob))
	}

	@Test
	fun pendingMessagesComeOldestFirst() = runTest {
		val queue = InMemoryMessageQueue()
		val alice = Uuid.random()
		val first = message(uid(1), alice, t0)
		val second = message(uid(2), alice, t0.plusSeconds(1))
		val third = message(uid(3), alice, t0.plusSeconds(2))

		queue.enqueue(second)
		queue.enqueue(first)
		queue.enqueue(third)

		assertEquals(listOf(first, second, third), queue.pending(alice))
	}

	@Test
	fun theSameIdForTheSameRecipientIsADuplicateAndIsNotStoredTwice() = runTest {
		val queue = InMemoryMessageQueue()
		val alice = Uuid.random()
		assertEquals(EnqueueResult.STORED, queue.enqueue(message(uid(1), alice)))
		assertEquals(EnqueueResult.DUPLICATE, queue.enqueue(message(uid(1), alice)))
		assertEquals(1, queue.pending(alice).size)
	}

	@Test
	fun theSameIdForDifferentRecipientsIsFine() = runTest {
		val queue = InMemoryMessageQueue()
		assertEquals(EnqueueResult.STORED, queue.enqueue(message(uid(1), Uuid.random())))
		assertEquals(EnqueueResult.STORED, queue.enqueue(message(uid(1), Uuid.random())))
	}

	@Test
	fun aFullQueueRejectsMoreForThatRecipientOnly() = runTest {
		val queue = InMemoryMessageQueue(maxPerRecipient = 3)
		val alice = Uuid.random()
		val bob = Uuid.random()
		repeat(3) { assertEquals(EnqueueResult.STORED, queue.enqueue(message(uid(it), alice))) }

		assertEquals(EnqueueResult.FULL, queue.enqueue(message(uid(3), alice)))
		assertEquals(3, queue.pending(alice).size)
		assertEquals(EnqueueResult.STORED, queue.enqueue(message(uid(0), bob)))
	}

	@Test
	fun acknowledgingDeletesTheMessage() = runTest {
		val queue = InMemoryMessageQueue()
		val alice = Uuid.random()
		queue.enqueue(message(uid(1), alice))
		queue.enqueue(message(uid(2), alice))

		assertTrue(queue.acknowledge(alice, uid(1)))

		assertEquals(listOf(uid(2)), queue.pending(alice).map { it.id })
		assertFalse(queue.acknowledge(alice, uid(1)))
	}

	@Test
	fun onlyTheRecipientCanAcknowledgeAMessage() = runTest {
		val queue = InMemoryMessageQueue()
		val alice = Uuid.random()
		queue.enqueue(message(uid(1), alice))

		assertFalse(queue.acknowledge(Uuid.random(), uid(1)))
		assertEquals(1, queue.pending(alice).size)
	}

	@Test
	fun aFreedSlotCanBeUsedAgainAfterAnAcknowledgement() = runTest {
		val queue = InMemoryMessageQueue(maxPerRecipient = 1)
		val alice = Uuid.random()
		queue.enqueue(message(uid(1), alice))
		assertEquals(EnqueueResult.FULL, queue.enqueue(message(uid(2), alice)))

		queue.acknowledge(alice, uid(1))

		assertEquals(EnqueueResult.STORED, queue.enqueue(message(uid(2), alice)))
	}

	@Test
	fun purgeRemovesAndReturnsOnlyMessagesStrictlyBeforeTheCutoff() = runTest {
		val queue = InMemoryMessageQueue()
		val alice = Uuid.random()
		val old = message(uid(10), alice, t0)
		val boundary = message(uid(11), alice, t0.plusSeconds(100))
		val recent = message(uid(12), alice, t0.plusSeconds(200))
		queue.enqueue(old)
		queue.enqueue(boundary)
		queue.enqueue(recent)

		val purged = queue.purgeOlderThan(t0.plusSeconds(100))

		assertEquals(listOf(old), purged)
		assertEquals(listOf(boundary, recent), queue.pending(alice))
	}

	@Test
	fun parallelEnqueuesOfTheSameIdStoreExactlyOnce() = runBlocking {
		repeat(100) { round ->
			val queue = InMemoryMessageQueue()
			val alice = Uuid.random()
			val startGun = CompletableDeferred<Unit>()
			val attempts = (1..100).map {
				async(Dispatchers.Default) {
					startGun.await()
					queue.enqueue(message(uid(99), alice))
				}
			}
			startGun.complete(Unit)

			val outcomes = attempts.awaitAll()
			assertEquals(1, outcomes.count { it == EnqueueResult.STORED }, "round $round")
			assertEquals(1, queue.pending(alice).size, "round $round")
		}
	}

	@Test
	fun parallelEnqueuesNeverExceedTheLimit() = runBlocking {
		repeat(50) { round ->
			val queue = InMemoryMessageQueue(maxPerRecipient = 50)
			val alice = Uuid.random()
			val startGun = CompletableDeferred<Unit>()
			val attempts = (1..200).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					queue.enqueue(message(uid(i), alice))
				}
			}
			startGun.complete(Unit)

			val outcomes = attempts.awaitAll()
			assertEquals(50, outcomes.count { it == EnqueueResult.STORED }, "round $round")
			assertEquals(150, outcomes.count { it == EnqueueResult.FULL }, "round $round")
			assertEquals(50, queue.pending(alice).size, "round $round")
		}
	}
}