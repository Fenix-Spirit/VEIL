import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/**
 * Step C14b, part 4b: sending while there is no connection.
 * MockEngine can't open a WebSocket, so a message that really leaves is tested in integration-tests.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VeilClientSendTest {
	private val paths = mutableListOf<String>()

	private val engine = MockEngine { request ->
		paths += request.url.encodedPath
		if (request.url.encodedPath == "/v1/auth/register") accountCreated() else respond("", HttpStatusCode.NotFound)
	}

	private suspend fun newClient() = VeilClient("https://veil.test", engine, FakeDisk().openVault())

	@Test
	fun withoutAConnectionSendWaitsAndUsesNothing() = runTest {
		val client = newClient()
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)

		val sending = launch { client.send("bob@server", "hi Bob") }
		advanceTimeBy(1.hours)
		runCurrent()
		// Ktor doesn't use the fake clock, so a request that shouldn't happen gets some real time to show up
		withContext(Dispatchers.Default) { delay(100.milliseconds) }
		runCurrent()

		assertTrue(sending.isActive, "it must still be waiting for a connection")
		assertEquals(listOf("/v1/auth/register"), paths, "fetching the bundle now could waste a prekey")
		sending.cancelAndJoin()
	}

	@Test
	fun sendingNeedsAnAccount() = runTest {
		// without this check it would wait forever, because connect needs an account too
		assertFailsWith<IllegalStateException> { newClient().send("bob@server", "hi Bob") }
	}
}
