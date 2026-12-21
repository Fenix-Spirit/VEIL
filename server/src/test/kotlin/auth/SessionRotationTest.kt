package auth

import com.spiritfenix.veil.server.auth.Session
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/**
 * Step 1 of refresh with rotation: the Session itself.
 * A refresh creates a NEW session in the same family and marks the old one as rotated.
 * A rotated session must be dead for both tokens, even before its expiry dates.
 */
class SessionRotationTest {
	private val created = Instant.parse("2026-12-21T10:00:00Z")
	private val session = Session(
		id = Uuid.random(),
		userId = Uuid.random(),
		deviceId = Uuid.random(),
		accessTokenHash = "access",
		refreshTokenHash = "refresh",
		accessExpiresAt = created.plusSeconds(900),
		refreshExpiresAt = created.plusSeconds(86_400),
		createdAt = created,
	)

	@Test
	fun aSessionFromLoginStartsItsOwnFamily() {
		// login and register never pass a familyId, so the family is named after the first session
		assertEquals(session.id, session.familyId)
	}

	@Test
	fun aNewSessionIsNotRotated() {
		assertNull(session.rotatedAt)
	}

	@Test
	fun aRotatedSessionRejectsItsAccessTokenBeforeExpiry() {
		// answer to "does the old access token die at rotation?": yes
		val rotated = session.copy(rotatedAt = created.plusSeconds(10))
		assertTrue(session.isAccessValid(created.plusSeconds(11)))
		assertFalse(rotated.isAccessValid(created.plusSeconds(11)))
	}

	@Test
	fun aRotatedSessionRejectsItsRefreshTokenBeforeExpiry() {
		val rotated = session.copy(rotatedAt = created.plusSeconds(10))
		assertTrue(session.isRefreshValid(created.plusSeconds(11)))
		assertFalse(rotated.isRefreshValid(created.plusSeconds(11)))
	}

	@Test
	fun rotatedIsNotTheSameAsRevoked() {
		// the refresh route will need to tell these apart: rotated + presented again = reuse
		val rotated = session.copy(rotatedAt = created.plusSeconds(10))
		assertNull(rotated.revokedAt)
	}

	@Test
	fun theNextSessionKeepsTheFamily() {
		val next = session.copy(id = Uuid.random(), familyId = session.familyId)
		assertEquals(session.familyId, next.familyId)
		assertTrue(next.id != next.familyId)
	}
}
