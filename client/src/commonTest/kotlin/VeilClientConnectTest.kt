import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Real time, because openRelay has a timeout and the client really waits between two tries. */
private fun realTimeTest(test: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, test) }

/**
 * Steps C14b and C17c, part 2: what can be tested about connecting without a real server.
 * MockEngine can't open a WebSocket, so every try fails, which is what a server that is down looks like.
 * Messages that really arrive are tested in integration-tests.
 */
class VeilClientConnectTest {
	/** A flow, because the client asks from another thread while the test waits. */
	private val paths = MutableStateFlow<List<String>>(emptyList())
	private var refreshStatus = HttpStatusCode.InternalServerError

	private val engine = MockEngine { request ->
		val path = request.url.encodedPath
		paths.update { it + path }
		when (path) {
			"/v1/auth/register" -> accountCreated()
			"/v1/auth/refresh" -> respond("", refreshStatus)
			else -> respond("this is not a WebSocket")
		}
	}

	private val disk = FakeDisk()
	private suspend fun newClient() = VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun VeilClient.registerAlice() =
		register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)

	private suspend fun awaitRequests(path: String, count: Int) {
		withTimeout(10.seconds) { paths.first { all -> all.count { it == path } >= count } }
	}

	@Test
	fun connectingNeedsAnAccount() = runTest {
		val client = newClient()

		assertFailsWith<IllegalStateException> { client.connect { } }

		assertEquals(emptyList(), paths.value, "without a token there is nothing to ask the server")
	}

	@Test
	fun itKeepsTryingAndWaitsLongerEachTime() = realTimeTest {
		val client = newClient()
		client.registerAlice()
		val start = TimeSource.Monotonic.markNow()
		val connecting = launch { client.connect { } }

		awaitRequests("/ws", 2)
		assertTrue(start.elapsedNow() >= 900.milliseconds, "the second try came at once")
		awaitRequests("/ws", 3)
		assertTrue(start.elapsedNow() >= 2900.milliseconds, "the wait did not grow")

		assertTrue(connecting.isActive)
		connecting.cancelAndJoin()
	}

	@Test
	fun aServerProblemDoesNotLogTheUserOut() = realTimeTest {
		newClient().registerAlice()
		// after a restart there is no access token, so connecting starts with a refresh
		val restarted = newClient()
		val connecting = launch { restarted.connect { } }

		awaitRequests("/v1/auth/refresh", 2)

		assertEquals("alice@server", restarted.watchLogin().first())
		connecting.cancelAndJoin()
	}

	@Test
	fun itStopsWhenTheSessionIsRefused() = realTimeTest {
		newClient().registerAlice()
		refreshStatus = HttpStatusCode.Unauthorized
		val restarted = newClient()

		withTimeout(10.seconds) { restarted.connect { } }

		assertNull(restarted.watchLogin().first())
		assertEquals(listOf("/v1/auth/register", "/v1/auth/refresh"), paths.value)
	}
}
