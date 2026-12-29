import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.net.ServerApi
import com.spiritfenix.veil.client.auth.SessionKeeper
import com.spiritfenix.veil.client.auth.SessionStore
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RefreshRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Real time, because a refresh has a time limit (runTest would skip straight to the end of it). */
private fun realTimeTest(test: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, test) }

private fun sessionNumber(n: Int) = AuthResponse("alice@server", "d1", "access-$n", "refresh-$n", 1800)

/** Like the real server: every refresh token works once, and using one twice ends the whole login. */
private class RotatingServer {
	/** The refresh tokens that arrived, in order. */
	val received = mutableListOf<String>()
	var isDown = false
	/** While this is set and not completed, the server receives a request but doesn't answer. */
	var gate: CompletableDeferred<Unit>? = null
	/** Completed when the first request arrives. */
	val arrived = CompletableDeferred<Unit>()
	private var newest = 0
	private var loggedOut = false

	fun logOut() { loggedOut = true }

	private val engine = MockEngine { request ->
		if (isDown) throw IllegalStateException("no network")
		val token = ProtocolJson.decodeFromString(
			RefreshRequest.serializer(),
			request.body.toByteArray().decodeToString(),
		).refreshToken
		received += token
		arrived.complete(Unit)
		gate?.await()
		if (token != "refresh-$newest") loggedOut = true
		if (loggedOut) {
			respond("", HttpStatusCode.Unauthorized)
		} else {
			newest++
			respond(
				ProtocolJson.encodeToString(AuthResponse.serializer(), sessionNumber(newest)),
				HttpStatusCode.OK,
				headersOf(HttpHeaders.ContentType, "application/json"),
			)
		}
	}

	val api = ServerApi("http://veil.test:8080", engine)
}

/** Step C17b, part 3: the one place that knows the access token, with one refresh at a time. */
class SessionKeeperTest {
	private val server = RotatingServer()
	private val disk = FakeDisk()

	/** Starts the app. Calling it again is a restart. */
	private suspend fun newKeeper() = SessionKeeper(server.api, SessionStore(disk.openVault()))

	private suspend fun loggedInKeeper() = newKeeper().also { it.start(sessionNumber(0)) }

	private suspend fun savedToken(): String? = SessionStore(disk.openVault()).load()

	@Test
	fun afterLoggingInTheTokenIsReadyWithoutAskingTheServer() = realTimeTest {
		val keeper = loggedInKeeper()

		assertEquals("access-0", keeper.accessToken())
		assertEquals("refresh-0", savedToken())
		assertEquals(emptyList(), server.received)
	}

	@Test
	fun aSessionThatCannotBeSavedIsNotUsed() = realTimeTest {
		val keeper = SessionKeeper(server.api, SessionStore(CrashingVault(disk.openVault(), allowedPuts = 0)))

		assertFailsWith<IllegalStateException> { keeper.start(sessionNumber(0)) }

		assertEquals(401, assertFailsWith<RequestFailed> { keeper.accessToken() }.status)
	}

	@Test
	fun aRejectedTokenIsReplaced() = realTimeTest {
		val keeper = loggedInKeeper()

		assertEquals("access-1", keeper.accessToken(rejected = "access-0"))

		assertEquals("refresh-1", savedToken())
		assertEquals("access-1", keeper.accessToken(), "the next request uses the new token at once")
		assertEquals(listOf("refresh-0"), server.received)
	}

	@Test
	fun theNextRefreshUsesTheNewRefreshToken() = realTimeTest {
		val keeper = loggedInKeeper()
		keeper.accessToken(rejected = "access-0")

		assertEquals("access-2", keeper.accessToken(rejected = "access-1"))

		assertEquals(listOf("refresh-0", "refresh-1"), server.received)
	}

	@Test
	fun requestsRejectedTogetherShareOneRefresh() = realTimeTest {
		val keeper = loggedInKeeper()

		val tokens = List(10) { async { keeper.accessToken(rejected = "access-0") } }.awaitAll()

		assertEquals(List(10) { "access-1" }, tokens)
		assertEquals(listOf("refresh-0"), server.received)
	}

	@Test
	fun aLateRejectionOfAnOldTokenDoesNotRefreshAgain() = realTimeTest {
		val keeper = loggedInKeeper()
		keeper.accessToken(rejected = "access-0")

		// a slow request, sent before the refresh, only now learns that access-0 is dead
		assertEquals("access-1", keeper.accessToken(rejected = "access-0"))

		assertEquals(listOf("refresh-0"), server.received)
	}

	@Test
	fun afterARestartTheSavedTokenIsEnough() = realTimeTest {
		loggedInKeeper()

		val restarted = newKeeper()

		assertEquals("access-1", restarted.accessToken())
		assertEquals("refresh-1", savedToken())
	}

	@Test
	fun aRefusalDeletesTheSavedToken() = realTimeTest {
		val keeper = loggedInKeeper()
		server.logOut()

		assertEquals(401, assertFailsWith<RequestFailed> { keeper.accessToken(rejected = "access-0") }.status)
		assertNull(savedToken())

		// the old access token is forgotten too, and the server isn't asked a second time
		assertEquals(401, assertFailsWith<RequestFailed> { keeper.accessToken() }.status)
		assertEquals(listOf("refresh-0"), server.received)
	}

	@Test
	fun aRefusalReachesEveryoneWaitingTogether() = realTimeTest {
		val keeper = loggedInKeeper()
		server.logOut()

		val statuses = List(10) {
			async { assertFailsWith<RequestFailed> { keeper.accessToken(rejected = "access-0") }.status }
		}.awaitAll()

		assertEquals(List<Int?>(10) { 401 }, statuses)
		assertEquals(listOf("refresh-0"), server.received)
	}

	@Test
	fun withoutANetworkNothingIsLost() = realTimeTest {
		val keeper = loggedInKeeper()
		server.isDown = true

		assertNull(assertFailsWith<RequestFailed> { keeper.accessToken(rejected = "access-0") }.status)
		assertEquals("refresh-0", savedToken())

		server.isDown = false
		assertEquals("access-1", keeper.accessToken(rejected = "access-0"))
	}

	@Test
	fun withoutALoginNothingIsSent() = realTimeTest {
		assertEquals(401, assertFailsWith<RequestFailed> { newKeeper().accessToken() }.status)

		assertEquals(emptyList(), server.received)
	}

	// ---- part 4: cancelling

	@Test
	fun cancellingTheRequestDoesNotLoseTheNewSession() = realTimeTest {
		val keeper = loggedInKeeper()
		val gate = CompletableDeferred<Unit>()
		server.gate = gate
		val screen = launch { keeper.accessToken(rejected = "access-0") }
		server.arrived.await()

		// the user closes the screen while the server is answering: refresh-0 is already used up
		screen.cancel()
		gate.complete(Unit)
		screen.join()

		assertEquals("refresh-1", savedToken())
		assertEquals("access-1", keeper.accessToken())
		assertEquals(listOf("refresh-0"), server.received)
	}

	@Test
	fun whoOnlyWaitsForTheRefreshCanBeCancelledAtOnce() = realTimeTest {
		val keeper = loggedInKeeper()
		val gate = CompletableDeferred<Unit>()
		server.gate = gate
		val refreshing = async { keeper.accessToken(rejected = "access-0") }
		server.arrived.await()
		// UNDISPATCHED: it runs until it waits for the lock, before the next line
		val waiting = launch(start = CoroutineStart.UNDISPATCHED) { keeper.accessToken(rejected = "access-0") }

		try {
			withTimeout(5.seconds) { waiting.cancelAndJoin() }
		} finally {
			gate.complete(Unit)
		}

		assertEquals("access-1", refreshing.await())
	}

	@Test
	fun aServerThatNeverAnswersDoesNotBlockForever() = realTimeTest {
		loggedInKeeper()
		val impatient = SessionKeeper(server.api, SessionStore(disk.openVault()), answerTimeout = 100.milliseconds)
		server.gate = CompletableDeferred()

		val error = withTimeout(5.seconds) { assertFailsWith<RequestFailed> { impatient.accessToken() } }

		assertNull(error.status, "no answer is not a refusal")
		assertEquals("refresh-0", savedToken())
	}

	// ---- part 5: running a request with the token

	@Test
	fun aRequestGetsTheCurrentToken() = realTimeTest {
		val keeper = loggedInKeeper()

		assertEquals("answer for access-0", keeper.withToken { token -> "answer for $token" })

		assertEquals(emptyList(), server.received)
	}

	@Test
	fun aRejectedRequestIsRepeatedWithTheNewToken() = realTimeTest {
		val keeper = loggedInKeeper()
		val used = mutableListOf<String>()

		val answer = keeper.withToken { token ->
			used += token
			if (token == "access-0") throw RequestFailed(401)
			"answer for $token"
		}

		assertEquals("answer for access-1", answer)
		assertEquals(listOf("access-0", "access-1"), used)
	}

	@Test
	fun aRequestIsRepeatedOnlyOnce() = realTimeTest {
		val keeper = loggedInKeeper()
		val used = mutableListOf<String>()

		// a server that rejects even its own new token must not send the app into an endless loop
		val error = assertFailsWith<RequestFailed> {
			keeper.withToken<Unit> { token ->
				used += token
				throw RequestFailed(401)
			}
		}

		assertEquals(401, error.status)
		assertEquals(listOf("access-0", "access-1"), used)
		assertEquals(listOf("refresh-0"), server.received)
	}

	@Test
	fun otherProblemsAreNotRepeated() = realTimeTest {
		val keeper = loggedInKeeper()

		for (status in listOf(500, 404, null)) {
			val used = mutableListOf<String>()

			val error = assertFailsWith<RequestFailed> {
				keeper.withToken<Unit> { token ->
					used += token
					throw RequestFailed(status)
				}
			}

			assertEquals(status, error.status)
			assertEquals(listOf("access-0"), used, "status $status says nothing about the token")
		}
		assertEquals(emptyList(), server.received)
	}

	@Test
	fun whenTheRefreshIsRefusedTheRequestIsNotRepeated() = realTimeTest {
		val keeper = loggedInKeeper()
		server.logOut()
		val used = mutableListOf<String>()

		val error = assertFailsWith<RequestFailed> {
			keeper.withToken<Unit> { token ->
				used += token
				throw RequestFailed(401)
			}
		}

		assertEquals(401, error.status)
		assertEquals(listOf("access-0"), used)
	}

	@Test
	fun requestsRunSideBySide() = realTimeTest {
		val keeper = loggedInKeeper()
		val slowRequest = CompletableDeferred<Unit>()
		val slow = async(start = CoroutineStart.UNDISPATCHED) { keeper.withToken { slowRequest.await() } }

		try {
			// the lock protects only the token: a slow request must not hold up the others
			withTimeout(5.seconds) { assertEquals("access-0", keeper.withToken { it }) }
		} finally {
			slowRequest.complete(Unit)
		}
		slow.await()
	}
}
