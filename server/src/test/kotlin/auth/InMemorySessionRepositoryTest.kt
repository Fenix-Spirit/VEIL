package auth

import com.spiritfenix.veil.server.auth.InMemorySessionRepository
import com.spiritfenix.veil.server.auth.Session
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class InMemorySessionRepositoryTest {
	private val now = Instant.parse("2026-12-13T10:00:00Z")

	private fun session(accessHash: String) = Session(
		id = Uuid.random(),
		userId = Uuid.random(),
		deviceId = Uuid.random(),
		accessTokenHash = accessHash,
		refreshTokenHash = "refresh-$accessHash",
		accessExpiresAt = now.plusSeconds(900),
		refreshExpiresAt = now.plusSeconds(86_400),
		createdAt = now,
	)

	@Test
	fun aCreatedSessionIsFoundByItsAccessHash() = runTest {
		val repository = InMemorySessionRepository()
		val session = session("access-1")
		repository.create(session)
		assertEquals(session, repository.findByAccessHash("access-1"))
	}

	@Test
	fun anUnknownHashFindsNothing() = runTest {
		val repository = InMemorySessionRepository()
		repository.create(session("access-1"))
		assertNull(repository.findByAccessHash("something-else"))
	}

	@Test
	fun revokingRecordsTheTimeAndTheSessionIsStillReturned() = runTest {
		val repository = InMemorySessionRepository()
		val session = session("access-1")
		repository.create(session)

		assertTrue(repository.revoke(session.id, now.plusSeconds(5)))

		val found = assertNotNull(repository.findByAccessHash("access-1"))
		assertEquals(now.plusSeconds(5), found.revokedAt)
		assertFalse(found.isAccessValid(now.plusSeconds(6)))
	}

	@Test
	fun revokingTwiceReturnsFalseAndKeepsTheFirstTime() = runTest {
		val repository = InMemorySessionRepository()
		val session = session("access-1")
		repository.create(session)

		assertTrue(repository.revoke(session.id, now.plusSeconds(5)))
		assertFalse(repository.revoke(session.id, now.plusSeconds(60)))
		assertEquals(now.plusSeconds(5), repository.findByAccessHash("access-1")?.revokedAt)
	}

	@Test
	fun revokingAnUnknownSessionReturnsFalse() = runTest {
		val repository = InMemorySessionRepository()
		assertFalse(repository.revoke(Uuid.random(), now))
	}

	@Test
	fun revokingOneSessionLeavesTheOthersUntouched() = runTest {
		val repository = InMemorySessionRepository()
		val first = session("access-1")
		val second = session("access-2")
		repository.create(first)
		repository.create(second)

		repository.revoke(first.id, now)

		assertNull(repository.findByAccessHash("access-2")?.revokedAt)
	}

	@Test
	fun ofManyParallelRevokesExactlyOneWins() = runBlocking {
		repeat(100) { round ->
			val repository = InMemorySessionRepository()
			val session = session("access-1")
			repository.create(session)
			val startGun = CompletableDeferred<Unit>()

			val attempts = (1..100).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					repository.revoke(session.id, now.plusSeconds(i.toLong()))
				}
			}
			startGun.complete(Unit)

			assertEquals(1, attempts.awaitAll().count { it }, "round $round: expected exactly one successful revoke")
		}
	}
}