import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Real time, so that the time limits below are real ones. */
private fun realTimeTest(test: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, test) }

/** What the "Connecting…" banner is drawn from. */
class ConnectionStateTest {

	private val engine = MockEngine { request ->
		if (request.url.encodedPath == "/v1/auth/register") {
			accountCreated()
		} else {
			// asked after connecting; a full pool, so nothing is uploaded
			respond(
				"""{"remaining":100}""",
				HttpStatusCode.OK,
				headersOf(HttpHeaders.ContentType, "application/json"),
			)
		}
	}

	private suspend fun Channel<Boolean>.next() = withTimeout(5.seconds) { receive() }

	@Test
	fun theAppSeesTheConnectionComeAndGo() = realTimeTest {
		val client = VeilClient("https://veil.test", engine, FakeDisk().openVault())
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		val connected = Channel<Boolean>(Channel.UNLIMITED)
		val watching = launch { client.watchConnection().collect { connected.send(it) } }
		assertFalse(connected.next(), "nothing has connected yet")

		val session = FakeWebSocketSession()
		val serving = launch { client.serve(RelayConnection(session)) {} }
		assertTrue(connected.next())

		session.incoming.close()
		assertFalse(connected.next(), "the connection is gone")

		serving.join()
		watching.cancelAndJoin()
	}
}
