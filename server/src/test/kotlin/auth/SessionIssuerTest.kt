package auth

import com.spiritfenix.veil.server.auth.AuthConfig
import com.spiritfenix.veil.server.auth.InMemorySessionRepository
import com.spiritfenix.veil.server.auth.SessionIssuer
import com.spiritfenix.veil.server.auth.User
import com.spiritfenix.veil.server.auth.tokenHash
import kotlinx.coroutines.test.runTest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class SessionIssuerTest {
	private val now = Instant.parse("2026-12-13T10:00:00Z")
	private val clock = Clock.fixed(now, ZoneOffset.UTC)
	private val config = AuthConfig(accessTtl = Duration.ofMinutes(15), refreshTtl = Duration.ofDays(30))
	private val user = User(Uuid.random(), "alice", "stored-hash")
	private val device = Uuid.random()

	@Test
	fun theIssuedAccessTokenFindsTheSession() = runTest {
		val sessions = InMemorySessionRepository()
		val tokens = SessionIssuer(sessions, config, clock).issue(user, device)

		val session = assertNotNull(sessions.findByAccessHash(tokenHash(tokens.accessToken)))
		assertEquals(user.uuid, session.userId)
		assertEquals(device, session.deviceId)
		assertEquals(device, tokens.deviceId)
	}

	@Test
	fun theRefreshTokenIsStoredAsItsHash() = runTest {
		val sessions = InMemorySessionRepository()
		val tokens = SessionIssuer(sessions, config, clock).issue(user, device)

		val session = assertNotNull(sessions.findByAccessHash(tokenHash(tokens.accessToken)))
		assertEquals(tokenHash(tokens.refreshToken), session.refreshTokenHash)
	}

	@Test
	fun rawTokensAreNeverStored() = runTest {
		val sessions = InMemorySessionRepository()
		val tokens = SessionIssuer(sessions, config, clock).issue(user, device)

		val session = assertNotNull(sessions.findByAccessHash(tokenHash(tokens.accessToken)))
		assertNotEquals(tokens.accessToken, session.accessTokenHash)
		assertNotEquals(tokens.refreshToken, session.refreshTokenHash)
		assertFalse(tokens.accessToken in session.toString())
		assertFalse(tokens.refreshToken in session.toString())
	}

	@Test
	fun timestampsComeFromTheClockAndTheConfig() = runTest {
		val sessions = InMemorySessionRepository()
		val tokens = SessionIssuer(sessions, config, clock).issue(user, device)

		val session = assertNotNull(sessions.findByAccessHash(tokenHash(tokens.accessToken)))
		assertEquals(now, session.createdAt)
		assertEquals(now.plus(config.accessTtl), session.accessExpiresAt)
		assertEquals(now.plus(config.refreshTtl), session.refreshExpiresAt)
		assertEquals(900L, tokens.expiresInSeconds)
		assertTrue(session.isAccessValid(now.plusSeconds(899)))
		assertFalse(session.isAccessValid(now.plusSeconds(900)))
	}

	@Test
	fun everyIssueGivesNewDistinctTokensAndANewSession() = runTest {
		val sessions = InMemorySessionRepository()
		val issuer = SessionIssuer(sessions, config, clock)
		val first = issuer.issue(user, device)
		val second = issuer.issue(user, device)

		assertNotEquals(first.accessToken, first.refreshToken)
		assertNotEquals(first.accessToken, second.accessToken)
		assertNotEquals(first.refreshToken, second.refreshToken)
		assertNotNull(sessions.findByAccessHash(tokenHash(first.accessToken)))
		assertNotNull(sessions.findByAccessHash(tokenHash(second.accessToken)))
	}

	@Test
	fun issuedTokensDoNotPrintTheTokens() = runTest {
		val tokens = SessionIssuer(InMemorySessionRepository(), config, clock).issue(user, device)
		assertFalse(tokens.accessToken in tokens.toString())
		assertFalse(tokens.refreshToken in tokens.toString())
	}

	@Test
	fun nonsenseLifetimesAreRejected() {
		assertFailsWith<IllegalArgumentException> { AuthConfig(Duration.ZERO, Duration.ofDays(1)) }
		assertFailsWith<IllegalArgumentException> { AuthConfig(Duration.ofMinutes(-5), Duration.ofDays(1)) }
		assertFailsWith<IllegalArgumentException> { AuthConfig(Duration.ofHours(1), Duration.ofMinutes(10)) }
	}
}