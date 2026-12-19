package relay

import com.spiritfenix.veil.protocol.ServerFrame
import com.spiritfenix.veil.server.relay.Connection
import com.spiritfenix.veil.server.relay.ConnectionRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class ConnectionRegistryTest {
	private class FakeConnection : Connection {
		override val sessionId: Uuid = Uuid.random()
		override val deviceId: Uuid = Uuid.random()
		override suspend fun send(frame: ServerFrame): Boolean = true
		override suspend fun close() {}
	}

	@Test
	fun aRegisteredConnectionIsFound() = runTest {
		val registry = ConnectionRegistry()
		val user = Uuid.random()
		val connection = FakeConnection()
		assertNull(registry.register(user, connection))
		assertSame(connection, registry.find(user))
		assertNull(registry.find(Uuid.random()))
	}

	@Test
	fun registeringAgainReplacesAndReturnsThePreviousConnection() = runTest {
		val registry = ConnectionRegistry()
		val user = Uuid.random()
		val old = FakeConnection()
		val new = FakeConnection()
		registry.register(user, old)

		assertSame(old, registry.register(user, new))
		assertSame(new, registry.find(user))
	}

	@Test
	fun unregisteringRemovesTheCurrentConnection() = runTest {
		val registry = ConnectionRegistry()
		val user = Uuid.random()
		val connection = FakeConnection()
		registry.register(user, connection)

		registry.unregister(user, connection)

		assertNull(registry.find(user))
	}

	@Test
	fun aReplacedConnectionCannotUnregisterItsSuccessor() = runTest {
		val registry = ConnectionRegistry()
		val user = Uuid.random()
		val old = FakeConnection()
		val new = FakeConnection()
		registry.register(user, old)
		registry.register(user, new)

		registry.unregister(user, old)

		assertSame(new, registry.find(user))
	}

	@Test
	fun usersAreIndependent() = runTest {
		val registry = ConnectionRegistry()
		val alice = Uuid.random()
		val bob = Uuid.random()
		val aliceConnection = FakeConnection()
		val bobConnection = FakeConnection()
		registry.register(alice, aliceConnection)
		registry.register(bob, bobConnection)

		registry.unregister(alice, aliceConnection)

		assertNull(registry.find(alice))
		assertSame(bobConnection, registry.find(bob))
	}

	@Test
	fun parallelRegistrationsLeaveExactlyOneAndReplaceEveryOtherOnce() = runBlocking {
		repeat(100) { round ->
			val registry = ConnectionRegistry()
			val user = Uuid.random()
			val connections = (1..100).map { FakeConnection() }
			val startGun = CompletableDeferred<Unit>()

			val attempts = connections.map { connection ->
				async(Dispatchers.Default) {
					startGun.await()
					registry.register(user, connection)
				}
			}
			startGun.complete(Unit)
			val replaced = attempts.awaitAll().filterNotNull()

			val current = registry.find(user)!!
			assertEquals(99, replaced.size, "round $round")
			assertEquals(99, replaced.toSet().size, "round $round: each replaced once")
			assertTrue(current !in replaced, "round $round: the current connection was never replaced")
		}
	}
}
