package auth

import MutableClock
import com.spiritfenix.veil.server.auth.InMemorySessionRepository
import com.spiritfenix.veil.server.auth.Session
import com.spiritfenix.veil.server.auth.SessionRepository
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.MessageQueue
import com.spiritfenix.veil.server.relay.QueuedMessage
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import testModule
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/** The hourly job in module() also cleans up expired sessions. Its first run is at startup. */
class SessionCleanupTest {
	private val now = Instant.parse("2026-12-22T10:00:00Z")

	private fun sessionsWithOneExpired() = InMemorySessionRepository().also { sessions ->
		val expired = Session(
			id = Uuid.random(),
			userId = Uuid.random(),
			deviceId = Uuid.random(),
			accessTokenHash = "access",
			refreshTokenHash = "refresh",
			accessExpiresAt = now.minusSeconds(100),
			refreshExpiresAt = now.minusSeconds(1),
			createdAt = now.minusSeconds(200),
		)
		runBlocking { sessions.create(expired) }
	}

	private suspend fun awaitCleanup(sessions: SessionRepository) = withContext(Dispatchers.Default) {
		withTimeoutOrNull(5.seconds) {
			while (sessions.findByRefreshHash("refresh") != null) delay(20.milliseconds)
			true
		}
	}

	@Test
	fun expiredSessionsAreDeletedAtStartup() = testApplication {
		val sessions = sessionsWithOneExpired()
		application { testModule(sessions = sessions, clock = MutableClock(now)) }
		startApplication()

		assertNotNull(awaitCleanup(sessions), "the expired session was not deleted")
	}

	@Test
	fun aFailingMessagePurgeDoesNotStopTheSessionCleanup() = testApplication {
		val sessions = sessionsWithOneExpired()
		val brokenQueue = object : MessageQueue by InMemoryMessageQueue() {
			override suspend fun purgeOlderThan(cutoff: Instant): List<QueuedMessage> = error("queue is down")
		}
		application { testModule(sessions = sessions, queue = brokenQueue, clock = MutableClock(now)) }
		startApplication()

		assertNotNull(awaitCleanup(sessions), "the expired session was not deleted")
	}
}
