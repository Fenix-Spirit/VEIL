package relay

import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.PostgresUserRepository
import com.spiritfenix.veil.server.auth.UserRepository
import com.spiritfenix.veil.server.relay.EnqueueResult
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.MessageQueue
import com.spiritfenix.veil.server.relay.PostgresMessageQueue
import com.spiritfenix.veil.server.relay.QueuedMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import migratedDatabase
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** The rules every MessageQueue must follow, whatever it stores messages in. */
abstract class MessageQueueContract {
	/** Messages need real users in PostgreSQL (foreign keys), so both come together. */
	class Stores(val users: UserRepository, val queue: MessageQueue)

	abstract fun newStores(maxPerRecipient: Int = 1000): Stores

	protected val t0: Instant = Instant.parse("2026-12-22T10:00:00Z")

	protected suspend fun Stores.newUserId(username: String): Uuid =
		assertNotNull(users.createUser(username, "HASH")).uuid

	protected fun uid(n: Int) = Uuid.fromLongs(0L, n.toLong())

	protected fun message(id: Uuid, from: Uuid, to: Uuid, receivedAt: Instant = t0) =
		QueuedMessage(id, from, to, Payload(PayloadHeader(n = 0, suite = 1), ct = "AAEC"), receivedAt)

	@Test
	fun everyFieldSurvivesIncludingTheWholeHeader() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		val first = message(uid(1), alice, bob).copy(
			payload = Payload(PayloadHeader(n = 4, suite = 2, ik = "ik", ek = "ek", spk = 5, opk = 6), ct = "Y3Q")
		)
		val later = message(uid(2), alice, bob, t0.plusSeconds(1))      // optional header fields are null here
		stores.queue.enqueue(first)
		stores.queue.enqueue(later)

		assertEquals(listOf(first, later), stores.queue.pending(bob))
		assertEquals(emptyList(), stores.queue.pending(alice))
	}

	@Test
	fun pendingIsOldestFirstAndKeepsArrivalOrderWhenTimesAreEqual() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		stores.queue.enqueue(message(uid(50), alice, bob, t0.plusSeconds(9)))
		// same moment, ids going down: sorting by id would give the wrong order
		for (n in 20 downTo 1) stores.queue.enqueue(message(uid(n), alice, bob))

		assertEquals((20 downTo 1).map { uid(it) } + uid(50), stores.queue.pending(bob).map { it.id })
	}

	@Test
	fun duplicatesAreCountedPerRecipient() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		assertEquals(EnqueueResult.STORED, stores.queue.enqueue(message(uid(1), alice, bob)))
		assertEquals(EnqueueResult.DUPLICATE, stores.queue.enqueue(message(uid(1), alice, bob)))
		assertEquals(EnqueueResult.STORED, stores.queue.enqueue(message(uid(1), bob, alice)))
		assertEquals(1, stores.queue.pending(bob).size)
	}

	@Test
	fun aFullQueueOnlyAffectsThatRecipientAndADuplicateIsStillADuplicate() = runTest {
		val stores = newStores(maxPerRecipient = 2)
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		stores.queue.enqueue(message(uid(1), alice, bob))
		stores.queue.enqueue(message(uid(2), alice, bob))

		assertEquals(EnqueueResult.FULL, stores.queue.enqueue(message(uid(3), alice, bob)))
		assertEquals(EnqueueResult.DUPLICATE, stores.queue.enqueue(message(uid(2), alice, bob)))
		assertEquals(EnqueueResult.STORED, stores.queue.enqueue(message(uid(3), bob, alice)))

		stores.queue.acknowledge(bob, uid(1))
		assertEquals(EnqueueResult.STORED, stores.queue.enqueue(message(uid(3), alice, bob)))
	}

	@Test
	fun onlyTheRecipientCanAcknowledgeAndOnlyOnce() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		stores.queue.enqueue(message(uid(1), alice, bob))
		stores.queue.enqueue(message(uid(2), alice, bob))

		assertFalse(stores.queue.acknowledge(alice, uid(1)))
		assertTrue(stores.queue.acknowledge(bob, uid(1)))
		assertFalse(stores.queue.acknowledge(bob, uid(1)))
		assertEquals(listOf(uid(2)), stores.queue.pending(bob).map { it.id })
	}

	@Test
	fun purgeReturnsAndDeletesOnlyWhatIsStrictlyOlder() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		val oldForBob = message(uid(1), alice, bob, t0)
		val oldForAlice = message(uid(2), bob, alice, t0)
		val boundary = message(uid(3), alice, bob, t0.plusSeconds(100))
		for (m in listOf(oldForBob, oldForAlice, boundary)) stores.queue.enqueue(m)

		assertEquals(setOf(oldForBob, oldForAlice), stores.queue.purgeOlderThan(t0.plusSeconds(100)).toSet())
		assertEquals(emptyList(), stores.queue.purgeOlderThan(t0.plusSeconds(100)))
		assertEquals(listOf(boundary), stores.queue.pending(bob))
	}

	@Test
	fun parallelEnqueuesNeverPassTheLimitOrStoreAnIdTwice() = runBlocking<Unit> {
		val stores = newStores(maxPerRecipient = 10)
		val alice = stores.newUserId("alice")
		repeat(5) { round ->
			val bob = stores.newUserId("bob$round")
			val startGun = CompletableDeferred<Unit>()
			val attempts = (1..40).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					stores.queue.enqueue(message(uid(i % 20), alice, bob))      // 20 ids, each sent twice
				}
			}
			startGun.complete(Unit)

			assertEquals(10, attempts.awaitAll().count { it == EnqueueResult.STORED }, "round $round")
			assertEquals(10, stores.queue.pending(bob).size, "round $round")
		}
	}

	@Test
	fun twoUsersCanMessageEachOtherAtTheSameTime() = runBlocking<Unit> {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		val startGun = CompletableDeferred<Unit>()
		val sends = (1..40).map { i ->
			async(Dispatchers.Default) {
				startGun.await()
				val (from, to) = if (i % 2 == 0) alice to bob else bob to alice
				stores.queue.enqueue(message(uid(i), from, to))
			}
		}
		startGun.complete(Unit)

		assertEquals(40, sends.awaitAll().count { it == EnqueueResult.STORED })
	}
}

class InMemoryMessageQueueContractTest : MessageQueueContract() {
	override fun newStores(maxPerRecipient: Int) =
		Stores(InMemoryUserRepository(), InMemoryMessageQueue(maxPerRecipient))
}

class PostgresMessageQueueTest : MessageQueueContract() {
	private var database = lazy { migratedDatabase() }

	override fun newStores(maxPerRecipient: Int): Stores {
		val exposed = database.value.exposed()
		return Stores(PostgresUserRepository(exposed), PostgresMessageQueue(exposed, maxPerRecipient))
	}

	@Test
	fun deletingEitherUserDeletesTheirWaitingMessages() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		val carol = stores.newUserId("carol")
		stores.queue.enqueue(message(uid(1), alice, bob))
		stores.queue.enqueue(message(uid(2), carol, alice))
		stores.queue.enqueue(message(uid(3), carol, bob))

		database.value.connect().use { c ->
			c.createStatement().use { it.executeUpdate("DELETE FROM users WHERE username = 'alice'") }
		}

		assertEquals(listOf(uid(3)), stores.queue.pending(bob).map { it.id })
		assertEquals(emptyList(), stores.queue.pending(alice))
	}
}
