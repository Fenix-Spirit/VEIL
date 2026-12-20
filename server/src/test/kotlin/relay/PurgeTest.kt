package relay

import com.spiritfenix.veil.protocol.MessageExpired
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.protocol.ServerFrame
import com.spiritfenix.veil.server.relay.Connection
import com.spiritfenix.veil.server.relay.ConnectionRegistry
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.QueuedMessage
import com.spiritfenix.veil.server.relay.purgeExpiredMessages
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

class PurgeTest {
	private val now = Instant.parse("2026-12-20T10:00:00Z")
	private val retention = Duration.ofDays(14)
	private val payload = Payload(PayloadHeader(n = 0, suite = 1), ct = "AAEC")

	private class RecordingConnection(private val accepts: Boolean = true) : Connection {
		override val sessionId: Uuid = Uuid.random()
		override val deviceId: Uuid = Uuid.random()
		val sent = mutableListOf<ServerFrame>()
		override suspend fun send(frame: ServerFrame): Boolean {
			if (accepts) sent += frame
			return accepts
		}
		override suspend fun close() {}
	}

	private fun message(sender: Uuid, recipient: Uuid, age: Duration, id: Uuid = Uuid.random()) =
		QueuedMessage(id, sender, recipient, payload, now.minus(age))

	@Test
	fun onlyMessagesOlderThanTheRetentionAreRemoved() = runTest {
		val queue = InMemoryMessageQueue()
		val registry = ConnectionRegistry()
		val alice = Uuid.random()
		val bob = Uuid.random()
		val old = message(alice, bob, Duration.ofDays(15))
		val exactlyAtTheLimit = message(alice, bob, Duration.ofDays(14))
		val recent = message(alice, bob, Duration.ofDays(1))
		listOf(old, exactlyAtTheLimit, recent).forEach { queue.enqueue(it) }

		val removed = purgeExpiredMessages(queue, registry, now, retention)

		assertEquals(1, removed)
		assertEquals(listOf(exactlyAtTheLimit.id, recent.id), queue.pending(bob).map { it.id })
	}

	@Test
	fun aConnectedSenderIsToldWhichOfTheirMessagesExpired() = runTest {
		val queue = InMemoryMessageQueue()
		val registry = ConnectionRegistry()
		val alice = Uuid.random()
		val carol = Uuid.random()
		val bob = Uuid.random()
		val aliceOld1 = message(alice, bob, Duration.ofDays(20))
		val aliceOld2 = message(alice, bob, Duration.ofDays(16))
		val carolOld = message(carol, bob, Duration.ofDays(18))
		val aliceRecent = message(alice, bob, Duration.ofDays(2))
		listOf(aliceOld1, aliceOld2, carolOld, aliceRecent).forEach { queue.enqueue(it) }
		val aliceConnection = RecordingConnection()
		registry.register(alice, aliceConnection)

		purgeExpiredMessages(queue, registry, now, retention)

		assertEquals(
			setOf(MessageExpired(id = aliceOld1.id.toString()), MessageExpired(id = aliceOld2.id.toString())),
			aliceConnection.sent.toSet(),
			"alice hears about her own expired messages only",
		)
	}

	@Test
	fun theRecipientIsNotToldAnything() = runTest {
		val queue = InMemoryMessageQueue()
		val registry = ConnectionRegistry()
		val alice = Uuid.random()
		val bob = Uuid.random()
		queue.enqueue(message(alice, bob, Duration.ofDays(20)))
		val bobConnection = RecordingConnection()
		registry.register(bob, bobConnection)

		purgeExpiredMessages(queue, registry, now, retention)

		assertEquals(emptyList(), bobConnection.sent)
	}

	@Test
	fun anOfflineSenderDoesNotStopThePurge() = runTest {
		val queue = InMemoryMessageQueue()
		val registry = ConnectionRegistry()
		val alice = Uuid.random()
		val bob = Uuid.random()
		queue.enqueue(message(alice, bob, Duration.ofDays(20)))
		queue.enqueue(message(alice, bob, Duration.ofDays(21)))

		assertEquals(2, purgeExpiredMessages(queue, registry, now, retention))
		assertEquals(emptyList(), queue.pending(bob))
	}

	@Test
	fun aFailingSenderConnectionDoesNotStopTheOthers() = runTest {
		val queue = InMemoryMessageQueue()
		val registry = ConnectionRegistry()
		val alice = Uuid.random()
		val carol = Uuid.random()
		val bob = Uuid.random()
		val fromAlice = message(alice, bob, Duration.ofDays(20))
		val fromCarol = message(carol, bob, Duration.ofDays(19))
		queue.enqueue(fromAlice)
		queue.enqueue(fromCarol)
		registry.register(alice, RecordingConnection(accepts = false))
		val carolConnection = RecordingConnection()
		registry.register(carol, carolConnection)

		assertEquals(2, purgeExpiredMessages(queue, registry, now, retention))
		assertEquals(listOf<ServerFrame>(MessageExpired(id = fromCarol.id.toString())), carolConnection.sent)
	}

	@Test
	fun anEmptyQueueIsFine() = runTest {
		assertEquals(0, purgeExpiredMessages(InMemoryMessageQueue(), ConnectionRegistry(), now, retention))
	}
}
