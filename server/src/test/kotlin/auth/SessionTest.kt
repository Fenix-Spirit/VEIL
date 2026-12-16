package auth

import com.spiritfenix.veil.server.auth.Session
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class SessionTest {
	private val created = Instant.parse("2026-12-13T10:00:00Z")
	private val session = Session(
		id = Uuid.random(),
		userId = Uuid.random(),
		deviceId = Uuid.random(),
		accessTokenHash = "ACCESS-HASH-7c2e91",
		refreshTokenHash = "REFRESH-HASH-7c2e91",
		accessExpiresAt = created.plusSeconds(900),
		refreshExpiresAt = created.plusSeconds(86_400),
		createdAt = created,
	)

	@Test
	fun accessIsValidBeforeItExpires() {
		assertTrue(session.isAccessValid(created.plusSeconds(899)))
	}

	@Test
	fun accessIsInvalidExactlyAtAndAfterExpiry() {
		assertFalse(session.isAccessValid(created.plusSeconds(900)))
		assertFalse(session.isAccessValid(created.plusSeconds(901)))
	}

	@Test
	fun refreshHasItsOwnExpiry() {
		assertFalse(session.isAccessValid(created.plusSeconds(1_000)))
		assertTrue(session.isRefreshValid(created.plusSeconds(1_000)))
		assertFalse(session.isRefreshValid(created.plusSeconds(86_400)))
	}

	@Test
	fun revokedSessionIsInvalidEvenBeforeExpiry() {
		val revoked = session.copy(revokedAt = created.plusSeconds(10))
		assertFalse(revoked.isAccessValid(created.plusSeconds(11)))
		assertFalse(revoked.isRefreshValid(created.plusSeconds(11)))
	}

	@Test
	fun toStringHidesHashesAndIdentities() {
		val text = session.toString()
		assertFalse("ACCESS-HASH-7c2e91" in text)
		assertFalse("REFRESH-HASH-7c2e91" in text)
		assertFalse(session.userId.toString() in text)
		assertFalse(session.deviceId.toString() in text)
	}
}