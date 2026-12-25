import com.spiritfenix.veil.client.RequestFailed
import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Step C14b, part 3b: what can be tested about connecting without a real server.
 * MockEngine can't open a WebSocket, so messages that really arrive are tested in integration-tests.
 */
class VeilClientConnectTest {
	private val paths = mutableListOf<String>()

	/** Registering works, everything else answers like a normal web page. */
	private val engine = MockEngine { request ->
		paths += request.url.encodedPath
		if (request.url.encodedPath == "/v1/auth/register") accountCreated() else respond("this is not a WebSocket")
	}

	private suspend fun newClient() = VeilClient("https://veil.test", engine, FakeDisk().openVault())

	@Test
	fun connectingNeedsAnAccount() = runTest {
		val client = newClient()

		assertFailsWith<IllegalStateException> { client.connect { } }

		assertEquals(emptyList(), paths, "without a token there is nothing to ask the server")
	}

	@Test
	fun afterRegisteringItTriesToOpenTheWebSocket() = runTest {
		val client = newClient()
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)

		// real time, because openRelay has a timeout (see ServerApiRelayTest)
		withContext(Dispatchers.Default) {
			assertFailsWith<RequestFailed> { client.connect { } }
		}

		assertEquals(listOf("/v1/auth/register", "/ws"), paths)
	}
}
