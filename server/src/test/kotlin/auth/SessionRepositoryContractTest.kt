package auth

import com.spiritfenix.veil.server.auth.InMemorySessionRepository
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.PostgresSessionRepository
import com.spiritfenix.veil.server.auth.PostgresUserRepository
import com.spiritfenix.veil.server.auth.Session
import com.spiritfenix.veil.server.auth.SessionRepository
import com.spiritfenix.veil.server.auth.UserRepository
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
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** The rules every SessionRepository must follow, whatever it stores sessions in. */
abstract class SessionRepositoryContract {
	/** Sessions need a real user in PostgreSQL (foreign key), so both repositories come together. */
	class Stores(val users: UserRepository, val sessions: SessionRepository)

	abstract fun newStores(): Stores

	protected val now: Instant = Instant.parse("2026-12-22T10:00:00Z")

	protected suspend fun Stores.newUserId(username: String = "alice"): Uuid =
		assertNotNull(users.createUser(username, "HASH")).uuid

	protected fun session(userId: Uuid, name: String) = Session(
		id = Uuid.random(),
		userId = userId,
		deviceId = Uuid.random(),
		accessTokenHash = "access-$name",
		refreshTokenHash = "refresh-$name",
		accessExpiresAt = now.plusSeconds(1_800),
		refreshExpiresAt = now.plusSeconds(86_400),
		createdAt = now,
	)

	protected fun nextOf(old: Session, name: String) = old.copy(
		id = Uuid.random(),
		familyId = old.familyId,
		accessTokenHash = "access-$name",
		refreshTokenHash = "refresh-$name",
		createdAt = now.plusSeconds(1),
	)

	@Test
	fun everyFieldSurvivesBeingStored() = runTest {
		val stores = newStores()
		// a familyId different from the id, so swapping the two columns can't go unnoticed
		val session = session(stores.newUserId(), "1").copy(familyId = Uuid.random())
		stores.sessions.create(session)

		assertEquals(session, stores.sessions.findByAccessHash("access-1"))
		assertEquals(session, stores.sessions.findByRefreshHash("refresh-1"))
	}

	@Test
	fun unknownOrSwappedHashesFindNothing() = runTest {
		val stores = newStores()
		stores.sessions.create(session(stores.newUserId(), "1"))
		assertNull(stores.sessions.findByAccessHash("refresh-1"))
		assertNull(stores.sessions.findByRefreshHash("access-1"))
	}

	@Test
	fun revokeWorksOnceAndKeepsTheFirstTime() = runTest {
		val stores = newStores()
		val userId = stores.newUserId()
		val session = session(userId, "1")
		stores.sessions.create(session)
		stores.sessions.create(session(userId, "2"))

		assertTrue(stores.sessions.revoke(session.id, now.plusSeconds(5)))
		assertFalse(stores.sessions.revoke(session.id, now.plusSeconds(60)))

		assertEquals(now.plusSeconds(5), stores.sessions.findByAccessHash("access-1")?.revokedAt)
		assertNull(assertNotNull(stores.sessions.findByAccessHash("access-2")).revokedAt)
	}

	@Test
	fun revokingAnUnknownSessionReturnsFalse() = runTest {
		assertFalse(newStores().sessions.revoke(Uuid.random(), now))
	}

	@Test
	fun revokingARotatedSessionKeepsItsRotationTime() = runTest {
		val stores = newStores()
		val old = session(stores.newUserId(), "1").also { stores.sessions.create(it) }
		stores.sessions.rotate(old.id, nextOf(old, "2"), now.plusSeconds(5))

		stores.sessions.revoke(old.id, now.plusSeconds(10))

		// rotatedAt is the evidence for reuse detection: revoking must not erase it
		val stored = assertNotNull(stores.sessions.findByRefreshHash("refresh-1"))
		assertEquals(now.plusSeconds(5), stored.rotatedAt)
		assertEquals(now.plusSeconds(10), stored.revokedAt)
	}

	@Test
	fun rotateMarksTheOldSessionAndStoresTheNext() = runTest {
		val stores = newStores()
		val old = session(stores.newUserId(), "1")
		stores.sessions.create(old)
		val next = nextOf(old, "2")

		assertTrue(stores.sessions.rotate(old.id, next, now.plusSeconds(5)))

		assertEquals(old.copy(rotatedAt = now.plusSeconds(5)), stores.sessions.findByRefreshHash("refresh-1"))
		assertEquals(next, stores.sessions.findByRefreshHash("refresh-2"))
	}

	@Test
	fun aFailedRotateStoresNothing() = runTest {
		val stores = newStores()
		val userId = stores.newUserId()
		val rotated = session(userId, "1").also { stores.sessions.create(it) }
		stores.sessions.rotate(rotated.id, nextOf(rotated, "2"), now.plusSeconds(5))
		val revoked = session(userId, "3").also { stores.sessions.create(it) }
		stores.sessions.revoke(revoked.id, now)
		val ghost = session(userId, "4")     // never created

		for (old in listOf(rotated, revoked, ghost)) {
			assertFalse(stores.sessions.rotate(old.id, nextOf(old, "late"), now.plusSeconds(9)))
			assertNull(stores.sessions.findByRefreshHash("refresh-late"))
		}
		assertEquals(now.plusSeconds(5), stores.sessions.findByRefreshHash("refresh-1")?.rotatedAt)
	}

	@Test
	fun revokeFamilyRevokesThatLoginOnly() = runTest {
		val stores = newStores()
		val userId = stores.newUserId()
		val first = session(userId, "1").also { stores.sessions.create(it) }
		stores.sessions.rotate(first.id, nextOf(first, "2"), now.plusSeconds(5))
		stores.sessions.create(session(userId, "other"))

		assertEquals(2, stores.sessions.revokeFamily(first.familyId, now.plusSeconds(10)))
		assertEquals(0, stores.sessions.revokeFamily(first.familyId, now.plusSeconds(20)))

		assertEquals(now.plusSeconds(10), stores.sessions.findByRefreshHash("refresh-1")?.revokedAt)
		assertEquals(now.plusSeconds(10), stores.sessions.findByRefreshHash("refresh-2")?.revokedAt)
		assertNull(assertNotNull(stores.sessions.findByRefreshHash("refresh-other")).revokedAt)
	}

	@Test
	fun deleteExpiredRemovesOnlySessionsWhoseRefreshTokenIsDead() = runTest {
		val stores = newStores()
		val userId = stores.newUserId()
		val end = now.plusSeconds(1_000)
		stores.sessions.create(session(userId, "past").copy(refreshExpiresAt = end.minusSeconds(1)))
		stores.sessions.create(session(userId, "exact").copy(refreshExpiresAt = end))
		val alive = session(userId, "alive").copy(accessExpiresAt = now, refreshExpiresAt = end.plusSeconds(1))
		stores.sessions.create(alive)

		assertEquals(2, stores.sessions.deleteExpired(end))
		assertEquals(0, stores.sessions.deleteExpired(end))

		assertNull(stores.sessions.findByRefreshHash("refresh-past"))
		assertNull(stores.sessions.findByRefreshHash("refresh-exact"))
		assertEquals(alive, stores.sessions.findByRefreshHash("refresh-alive"), "an expired ACCESS token is normal")
	}

	@Test
	fun deleteExpiredKeepsRotatedAndRevokedSessionsThatHaveNotExpired() = runTest {
		val stores = newStores()
		val userId = stores.newUserId()
		val rotated = session(userId, "1").also { stores.sessions.create(it) }
		stores.sessions.rotate(rotated.id, nextOf(rotated, "2"), now)
		val revoked = session(userId, "3").also { stores.sessions.create(it) }
		stores.sessions.revoke(revoked.id, now)

		assertEquals(0, stores.sessions.deleteExpired(now.plusSeconds(10)))

		// without the rotated row, a stolen old token would no longer be recognised as reuse
		assertNotNull(stores.sessions.findByRefreshHash("refresh-1"))
		assertNotNull(stores.sessions.findByRefreshHash("refresh-3"))
	}

	@Test
	fun ofManyParallelRotationsExactlyOneWins() = runBlocking<Unit> {
		val stores = newStores()
		val userId = stores.newUserId()
		repeat(10) { round ->
			val old = session(userId, "old-$round").also { stores.sessions.create(it) }
			val startGun = CompletableDeferred<Unit>()
			val attempts = (1..30).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					stores.sessions.rotate(old.id, nextOf(old, "$round-$i"), now.plusSeconds(i.toLong()))
				}
			}
			startGun.complete(Unit)

			assertEquals(1, attempts.awaitAll().count { it }, "round $round: expected exactly one winner")
			val stored = (1..30).count { stores.sessions.findByRefreshHash("refresh-$round-$it") != null }
			assertEquals(1, stored, "round $round: only the winner's session may be stored")
		}
	}
}

class InMemorySessionRepositoryContractTest : SessionRepositoryContract() {
	override fun newStores() = Stores(InMemoryUserRepository(), InMemorySessionRepository())
}

class PostgresSessionRepositoryTest : SessionRepositoryContract() {
	override fun newStores(): Stores {
		val database = migratedDatabase().exposed()
		return Stores(PostgresUserRepository(database), PostgresSessionRepository(database))
	}

	@Test
	fun ifStoringTheNextSessionFailsTheOldOneStaysUsable() = runTest {
		val stores = newStores()
		val old = session(stores.newUserId(), "1").also { stores.sessions.create(it) }
		// next reuses the old access hash, so the INSERT breaks the unique rule after the UPDATE ran
		val broken = nextOf(old, "2").copy(accessTokenHash = old.accessTokenHash)

		assertFails { stores.sessions.rotate(old.id, broken, now.plusSeconds(5)) }

		assertEquals(old, stores.sessions.findByRefreshHash("refresh-1"), "the UPDATE must be rolled back too")
	}
}
