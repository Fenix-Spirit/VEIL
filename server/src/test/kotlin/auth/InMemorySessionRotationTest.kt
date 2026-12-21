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
import kotlin.test.*
import kotlin.uuid.Uuid

/**
 * Step 2 of refresh with rotation: the repository.
 * - findByRefreshHash must return rotated/revoked sessions too (reuse detection needs them)
 * - rotate is a compare-and-set: exactly one caller can rotate a given session
 * - revokeFamily kills every session that came from the same login
 */
class InMemorySessionRotationTest {
	private val now = Instant.parse("2026-12-21T10:00:00Z")

	private fun session(name: String) = Session(
		id = Uuid.random(),
		userId = Uuid.random(),
		deviceId = Uuid.random(),
		accessTokenHash = "access-$name",
		refreshTokenHash = "refresh-$name",
		accessExpiresAt = now.plusSeconds(900),
		refreshExpiresAt = now.plusSeconds(86_400),
		createdAt = now,
	)

	/** What the refresh route will build: new id and hashes, same user, device and family. */
	private fun nextOf(old: Session, name: String) = old.copy(
		id = Uuid.random(),
		familyId = old.familyId,
		accessTokenHash = "access-$name",
		refreshTokenHash = "refresh-$name",
		createdAt = now.plusSeconds(1),
	)

	@Test
	fun aCreatedSessionIsFoundByItsRefreshHash() = runTest {
		val repository = InMemorySessionRepository()
		val session = session("1")
		repository.create(session)
		assertEquals(session, repository.findByRefreshHash("refresh-1"))
		assertNull(repository.findByRefreshHash("refresh-unknown"))
	}

	@Test
	fun accessAndRefreshHashesAreNotInterchangeable() = runTest {
		val repository = InMemorySessionRepository()
		repository.create(session("1"))
		assertNull(repository.findByRefreshHash("access-1"))
		assertNull(repository.findByAccessHash("refresh-1"))
	}

	@Test
	fun rotateMarksTheOldSessionAndStoresTheNext() = runTest {
		val repository = InMemorySessionRepository()
		val old = session("1")
		repository.create(old)
		val next = nextOf(old, "2")

		assertTrue(repository.rotate(old.id, next, now.plusSeconds(5)))

		val oldNow = assertNotNull(repository.findByRefreshHash("refresh-1"))   // still found: needed for reuse
		assertEquals(now.plusSeconds(5), oldNow.rotatedAt)
		assertNull(oldNow.revokedAt)
		assertEquals(next, repository.findByRefreshHash("refresh-2"))
		assertEquals(next, repository.findByAccessHash("access-2"))
	}

	@Test
	fun anAlreadyRotatedSessionCannotBeRotatedAgain() = runTest {
		val repository = InMemorySessionRepository()
		val old = session("1")
		repository.create(old)
		assertTrue(repository.rotate(old.id, nextOf(old, "2"), now.plusSeconds(5)))

		assertFalse(repository.rotate(old.id, nextOf(old, "3"), now.plusSeconds(6)))
		assertNull(repository.findByRefreshHash("refresh-3"), "a failed rotate must store nothing")
		assertEquals(now.plusSeconds(5), repository.findByRefreshHash("refresh-1")?.rotatedAt)
	}

	@Test
	fun aRevokedSessionCannotBeRotated() = runTest {
		val repository = InMemorySessionRepository()
		val old = session("1")
		repository.create(old)
		repository.revoke(old.id, now)

		assertFalse(repository.rotate(old.id, nextOf(old, "2"), now.plusSeconds(5)))
		assertNull(repository.findByRefreshHash("refresh-2"))
	}

	@Test
	fun rotatingAnUnknownSessionFails() = runTest {
		val repository = InMemorySessionRepository()
		val ghost = session("1")     // never created
		assertFalse(repository.rotate(ghost.id, nextOf(ghost, "2"), now))
		assertNull(repository.findByRefreshHash("refresh-2"))
	}

	@Test
	fun revokeFamilyRevokesEverySessionOfThatLoginOnly() = runTest {
		val repository = InMemorySessionRepository()
		val first = session("1")
		repository.create(first)
		val second = nextOf(first, "2")
		repository.rotate(first.id, second, now.plusSeconds(5))
		val stranger = session("other")
		repository.create(stranger)

		assertEquals(2, repository.revokeFamily(first.familyId, now.plusSeconds(10)))

		assertEquals(now.plusSeconds(10), repository.findByRefreshHash("refresh-1")?.revokedAt)
		assertEquals(now.plusSeconds(10), repository.findByRefreshHash("refresh-2")?.revokedAt)
		assertNull(repository.findByRefreshHash("refresh-other")?.revokedAt)
	}

	@Test
	fun revokeFamilyKeepsAnEarlierRevocationTime() = runTest {
		val repository = InMemorySessionRepository()
		val first = session("1")
		repository.create(first)
		repository.revoke(first.id, now.plusSeconds(3))

		assertEquals(0, repository.revokeFamily(first.familyId, now.plusSeconds(10)))
		assertEquals(now.plusSeconds(3), repository.findByRefreshHash("refresh-1")?.revokedAt)
	}

	@Test
	fun ofManyParallelRotationsExactlyOneWins() = runBlocking {
		repeat(100) { round ->
			val repository = InMemorySessionRepository()
			val old = session("1")
			repository.create(old)
			val startGun = CompletableDeferred<Unit>()

			val attempts = (1..50).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					repository.rotate(old.id, nextOf(old, "next-$i"), now.plusSeconds(i.toLong()))
				}
			}
			startGun.complete(Unit)
			val results = attempts.awaitAll()

			assertEquals(1, results.count { it }, "round $round: expected exactly one winner")
			val stored = (1..50).count { repository.findByRefreshHash("refresh-next-$it") != null }
			assertEquals(1, stored, "round $round: only the winner's session may be stored")
		}
	}
}
