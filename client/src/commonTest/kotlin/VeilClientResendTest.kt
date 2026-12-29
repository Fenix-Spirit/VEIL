import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.SendResult
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.ErrorCode
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.MessageAccepted
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.SendMessage
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Real time, so that the client's time limit for an answer is not skipped. */
private fun realTimeTest(test: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, test) }

/** Step C17c, part 3b: a message whose connection dies is sent again over the next one. */
class VeilClientResendTest {
	private val bob = "bob@server"
	private val disk = FakeDisk()
	private val bundleRequests = MutableStateFlow(0)

	private enum class Behaviour { ACCEPTS, REFUSES, DIES_BEFORE_ANSWERING }

	/** Plays the server on one connection. */
	private class FakeServer(private val behaviour: Behaviour) : FakeWebSocketSession() {
		val received = mutableListOf<SendMessage>()

		override suspend fun send(frame: Frame) {
			val text = (frame as Frame.Text).readText()
			val message = ProtocolJson.decodeFromString(ClientFrame.serializer(), text) as SendMessage
			received += message
			when (behaviour) {
				Behaviour.ACCEPTS -> serverSends(MessageAccepted(message.id))
				Behaviour.REFUSES -> serverSends(ErrorFrame(message.id, ErrorCode.TOO_MANY_REQUESTS, retryable = true))
				Behaviour.DIES_BEFORE_ANSWERING -> incoming.close()
			}
		}
	}

	/** Nothing can be written to it, but it has not noticed yet that it is closed. */
	private class BrokenConnection : FakeWebSocketSession() {
		val attempts = MutableStateFlow(0)

		override suspend fun send(frame: Frame) {
			attempts.update { it + 1 }
			error("broken pipe")
		}
	}

	private suspend fun registeredClient(): VeilClient {
		val bundle = newOwnKeys().asFetchedBundle()
		val engine = MockEngine { request ->
			val path = request.url.encodedPath
			if (path == "/v1/auth/register") {
				accountCreated()
			} else if (path == "/v1/keys/prekeys") {
				// asked after connecting; a full pool, so nothing is uploaded
				respond(
					"""{"remaining":100}""",
					HttpStatusCode.OK,
					headersOf(HttpHeaders.ContentType, "application/json"),
				)
			} else {
				bundleRequests.update { it + 1 }
				respond(
					ProtocolJson.encodeToString(FetchedKeyBundle.serializer(), bundle),
					HttpStatusCode.OK,
					headersOf(HttpHeaders.ContentType, "application/json"),
				)
			}
		}
		val client = VeilClient("https://veil.test", engine, disk.openVault())
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		return client
	}

	/** The only message in the chat with Bob, read from Alice's disk. */
	private suspend fun saved(): StoredMessage = HistoryStore(disk.openVault()).latest(bob, 50).single()

	@Test
	fun aMessageIsSentAgainOverTheNextConnection() = realTimeTest {
		val client = registeredClient()
		val dying = FakeServer(Behaviour.DIES_BEFORE_ANSWERING)
		val working = FakeServer(Behaviour.ACCEPTS)
		val first = launch { client.serve(RelayConnection(dying)) {} }
		val sending = async { client.send(bob, "hi Bob") }
		withTimeout(5.seconds) { first.join() }

		val second = launch { client.serve(RelayConnection(working)) {} }

		assertEquals<SendResult>(SendResult.Sent, withTimeout(5.seconds) { sending.await() })
		assertEquals(dying.received, working.received, "the same id and the same payload")
		assertEquals(1, bundleRequests.value, "the message was encrypted only once")
		assertTrue(saved().sent)
		second.cancelAndJoin()
	}

	@Test
	fun tryingAgainAlsoSurvivesADeadConnection() = realTimeTest {
		val client = registeredClient()
		HistoryStore(disk.openVault()).append(bob, StoredMessage("id 1", true, 1_000, "hi Bob", false))
		val dying = FakeServer(Behaviour.DIES_BEFORE_ANSWERING)
		val working = FakeServer(Behaviour.ACCEPTS)
		val first = launch { client.serve(RelayConnection(dying)) {} }
		val sending = async { client.sendAgain(bob, "id 1") }
		withTimeout(5.seconds) { first.join() }

		val second = launch { client.serve(RelayConnection(working)) {} }

		assertEquals<SendResult>(SendResult.Sent, withTimeout(5.seconds) { sending.await() })
		assertEquals(dying.received, working.received)
		second.cancelAndJoin()
	}

	@Test
	fun aDeadConnectionIsNotTriedTwice() = realTimeTest {
		val client = registeredClient()
		val broken = BrokenConnection()
		val first = launch { client.serve(RelayConnection(broken)) {} }
		val sending = async { client.send(bob, "hi Bob") }
		withTimeout(5.seconds) { broken.attempts.first { it > 0 } }
		delay(200.milliseconds)

		assertEquals(1, broken.attempts.value, "it must wait for another connection")
		assertTrue(sending.isActive)

		first.cancelAndJoin()
		val second = launch { client.serve(RelayConnection(FakeServer(Behaviour.ACCEPTS))) {} }
		assertEquals<SendResult>(SendResult.Sent, withTimeout(5.seconds) { sending.await() })
		second.cancelAndJoin()
	}

	@Test
	fun aRefusedMessageIsNotSentAgain() = realTimeTest {
		val client = registeredClient()
		val refusing = FakeServer(Behaviour.REFUSES)
		val connection = launch { client.serve(RelayConnection(refusing)) {} }

		assertFailsWith<RequestFailed> { withTimeout(5.seconds) { client.send(bob, "hi Bob") } }

		assertEquals(1, refusing.received.size)
		connection.cancelAndJoin()
	}
}
