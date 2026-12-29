import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.net.ServerApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Step C13: the address of the WebSocket, and what happens when it can't be opened.
 * MockEngine can't be a real WebSocket server, so a successful connection is tested in integration-tests.
 */
class ServerApiRelayTest {
	/** A server that answers like a normal web page, so opening the WebSocket always fails. */
	private val engine = MockEngine { respond("this is not a WebSocket") }

	/**
	 * Ktor works outside of runTest's fake clock. With the fake clock, the 10 seconds of openRelay
	 * would be over before Ktor even starts. Dispatchers.Default uses the real time.
	 */
	private suspend fun openingFails(serverUrl: String, engine: MockEngine) = withContext(Dispatchers.Default) {
		assertFailsWith<RequestFailed> { ServerApi(serverUrl, engine).openRelay("access-1") }
	}

	private suspend fun addressUsedFor(serverUrl: String): String {
		openingFails(serverUrl, engine)
		return engine.requestHistory.single().url.toString()
	}

	@Test
	fun httpBecomesWsAndKeepsThePort() = runTest {
		assertEquals("ws://veil.test:8080/ws", addressUsedFor("http://veil.test:8080"))
	}

	@Test
	fun httpsBecomesWss() = runTest {
		// wss is the encrypted one. Falling back to ws would send the token readable over the network
		assertEquals("wss://veil.test/ws", addressUsedFor("https://veil.test"))
	}

	@Test
	fun aSlashAtTheEndOfTheAddressIsFine() = runTest {
		assertEquals("wss://veil.test/ws", addressUsedFor("https://veil.test/"))
	}

	@Test
	fun noNetworkFails() = runTest {
		var tried = false
		val broken = MockEngine {
			tried = true
			throw Error("no network")
		}

		openingFails("http://veil.test:8080", broken)

		assertTrue(tried, "it must fail because of the network, and not because of the timeout")
	}
}
