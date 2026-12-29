import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.toBase64
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.keys.ReplenishPrekeysRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Real time, so that waiting for the client's request is a real wait. */
private fun realTimeTest(test: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, test) }

/** Step C17d, part 4b: after connecting, a pool of one-time prekeys that runs low is filled up again. */
class PrekeyRefillTest {
	private val disk = FakeDisk()
	private var remaining = 100
	private var countStatus = HttpStatusCode.OK
	private var uploadStatus = HttpStatusCode.OK
	private val asked = MutableStateFlow(0)
	private val uploads = MutableStateFlow<List<ReplenishPrekeysRequest>>(emptyList())

	private val json = headersOf(HttpHeaders.ContentType, "application/json")

	private val engine = MockEngine { request ->
		when {
			request.url.encodedPath == "/v1/auth/register" -> accountCreated()
			request.method == HttpMethod.Get -> {
				asked.update { it + 1 }
				respond("""{"remaining":$remaining}""", countStatus, json)
			}
			else -> {
				val body = request.body.toByteArray().decodeToString()
				uploads.update { it + ProtocolJson.decodeFromString(ReplenishPrekeysRequest.serializer(), body) }
				respond("""{"remaining":100}""", uploadStatus, json)
			}
		}
	}

	private suspend fun registeredClient(): VeilClient {
		val client = VeilClient("https://veil.test", engine, disk.openVault())
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		return client
	}

	private fun CoroutineScope.online(client: VeilClient) =
		launch { client.serve(RelayConnection(FakeWebSocketSession())) {} }

	private suspend fun awaitTheQuestion(times: Int = 1) {
		withTimeout(5.seconds) { asked.first { it >= times } }
		delay(200.milliseconds) // whatever follows the answer has happened by now
	}

	@Test
	fun aLowPoolIsFilledBackToOneHundred() = realTimeTest {
		val client = registeredClient()
		remaining = 19

		val connection = online(client)
		val upload = withTimeout(5.seconds) { uploads.first { it.isNotEmpty() } }.single()

		// registering made the ids 1 to 100
		assertEquals((101..181).toList(), upload.oneTimePrekeys.map { it.id })
		val saved = assertNotNull(KeyStore(disk.openVault()).loadOwnKeys())
		for (prekey in upload.oneTimePrekeys) {
			assertEquals(prekey.publicKey, assertNotNull(saved.oneTimePrekeys[prekey.id]).publicKey.toBase64())
		}
		connection.cancelAndJoin()
	}

	@Test
	fun aPoolThatIsNotLowIsLeftAlone() = realTimeTest {
		val client = registeredClient()
		remaining = 20

		val connection = online(client)
		awaitTheQuestion()

		assertEquals(emptyList(), uploads.value)
		connection.cancelAndJoin()
	}

	@Test
	fun everyConnectionAsksAgain() = realTimeTest {
		val client = registeredClient()
		val first = online(client)
		awaitTheQuestion()
		first.cancelAndJoin()

		val second = online(client)
		awaitTheQuestion(times = 2)

		second.cancelAndJoin()
	}

	@Test
	fun aFailedCountDoesNotEndTheConnection() = realTimeTest {
		val client = registeredClient()
		countStatus = HttpStatusCode.InternalServerError

		val connection = online(client)
		awaitTheQuestion()

		assertTrue(connection.isActive, "chatting must go on without the top up")
		assertEquals(emptyList(), uploads.value)
		connection.cancelAndJoin()
	}

	@Test
	fun aRefusedUploadDoesNotEndTheConnection() = realTimeTest {
		val client = registeredClient()
		remaining = 0
		uploadStatus = HttpStatusCode.Conflict

		val connection = online(client)
		withTimeout(5.seconds) { uploads.first { it.isNotEmpty() } }
		delay(200.milliseconds)

		assertTrue(connection.isActive)
		connection.cancelAndJoin()
	}
}
