package auth

import MutableClock
import com.spiritfenix.veil.server.auth.InMemorySessionRepository
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.SessionIssuer
import com.spiritfenix.veil.server.auth.tokenHash
import kotlinx.coroutines.test.runTest
import testConfig
import testDummyHash
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Step 3a of refresh with rotation: the issuer builds the next session.
 * Same user, device and family; new id and tokens; expiry slides forward from "now".
 */
class SessionIssuerRotateTest {
	private val start = Instant.parse("2026-12-21T10:00:00Z")

	private class Setup {
		val clock = MutableClock(Instant.parse("2026-12-21T10:00:00Z"))
		val sessions = InMemorySessionRepository()
		val users = InMemoryUserRepository()
		val issuer = SessionIssuer(sessions, testConfig, clock)
	}

	private suspend fun Setup.loginSession(): Pair<com.spiritfenix.veil.server.auth.IssuedTokens, com.spiritfenix.veil.server.auth.Session> {
		val user = assertNotNull(users.createUser("alice", testDummyHash))
		val tokens = issuer.issue(user, kotlin.uuid.Uuid.random())
		val session = assertNotNull(sessions.findByAccessHash(tokenHash(tokens.accessToken)))
		return tokens to session
	}

	@Test
	fun rotateIssuesFreshTokensForTheSameUserDeviceAndFamily() = runTest {
		val s = Setup()
		val (oldTokens, old) = s.loginSession()

		val newTokens = assertNotNull(s.issuer.rotate(old))

		assertNotEquals(oldTokens.accessToken, newTokens.accessToken)
		assertNotEquals(oldTokens.refreshToken, newTokens.refreshToken)
		assertNotEquals(newTokens.accessToken, newTokens.refreshToken)
		assertEquals(old.deviceId.toString(), newTokens.deviceId.toString())

		val next = assertNotNull(s.sessions.findByAccessHash(tokenHash(newTokens.accessToken)))
		assertNotEquals(old.id, next.id)
		assertEquals(old.userId, next.userId)
		assertEquals(old.deviceId, next.deviceId)
		assertEquals(old.familyId, next.familyId)
		assertEquals(tokenHash(newTokens.refreshToken), next.refreshTokenHash)
	}

	@Test
	fun theOldSessionIsMarkedRotatedAtTheSameMomentTheNextIsCreated() = runTest {
		val s = Setup()
		val (oldTokens, old) = s.loginSession()
		s.clock.advance(Duration.ofDays(3))

		val newTokens = assertNotNull(s.issuer.rotate(old))

		val oldNow = assertNotNull(s.sessions.findByRefreshHash(tokenHash(oldTokens.refreshToken)))
		val next = assertNotNull(s.sessions.findByAccessHash(tokenHash(newTokens.accessToken)))
		assertEquals(start.plus(Duration.ofDays(3)), oldNow.rotatedAt)
		assertEquals(oldNow.rotatedAt, next.createdAt, "one clock reading for the whole rotation")
	}

	@Test
	fun expirySlidesForwardFromTheMomentOfRotation() = runTest {
		val s = Setup()
		val (_, old) = s.loginSession()
		s.clock.advance(Duration.ofDays(20))
		val rotatedAt = start.plus(Duration.ofDays(20))

		val newTokens = assertNotNull(s.issuer.rotate(old))
		val next = assertNotNull(s.sessions.findByAccessHash(tokenHash(newTokens.accessToken)))

		assertEquals(rotatedAt.plus(testConfig.refreshTtl), next.refreshExpiresAt)   // not old.refreshExpiresAt
		assertEquals(rotatedAt.plus(testConfig.accessTtl), next.accessExpiresAt)
		assertEquals(testConfig.accessTtl.seconds, newTokens.expiresInSeconds)
	}

	@Test
	fun rawTokensAreNeverStored() = runTest {
		val s = Setup()
		val (_, old) = s.loginSession()
		val newTokens = assertNotNull(s.issuer.rotate(old))
		assertNull(s.sessions.findByAccessHash(newTokens.accessToken))
		assertNull(s.sessions.findByRefreshHash(newTokens.refreshToken))
	}

	@Test
	fun rotatingTheSameSessionTwiceGivesNullTheSecondTime() = runTest {
		val s = Setup()
		val (_, old) = s.loginSession()
		assertNotNull(s.issuer.rotate(old))
		assertNull(s.issuer.rotate(old))      // the race loser: the route turns this into a plain 401
	}

	@Test
	fun aLoggedOutSessionCannotBeRotated() = runTest {
		val s = Setup()
		val (_, old) = s.loginSession()
		s.sessions.revoke(old.id, start)
		assertNull(s.issuer.rotate(old))
	}
}
