import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.relay.RelayClient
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step C16c, part 2b: one attempt to send a message that is already in the history. */
class VeilClientTransmitTest {
	private val alice = "alice@server"
	private val bob = "bob@server"
	private val disk = FakeDisk()

	/** How often the client asked for Bob's keys. */
	private var bundleRequests = 0

	/** What `send` saves before it waits for a connection. */
	private val waiting = StoredMessage("id 1", fromMe = true, timestampMillis = 1_000, text = "hi Bob", sent = false)

	/** The only message in the chat with Bob, read from Alice's disk. */
	private suspend fun saved(): StoredMessage = HistoryStore(disk.openVault()).latest(bob, 50).single()

	/** Alice is registered and has one waiting message. Without a bundle, Bob has no account. */
	private suspend fun aliceWithAWaitingMessage(bundle: FetchedKeyBundle?): VeilClient {
		val engine = MockEngine { request ->
			if (request.url.encodedPath == "/v1/auth/register") {
				accountCreated()
			} else {
				bundleRequests++
				if (bundle == null) {
					respond("", HttpStatusCode.NotFound)
				} else {
					respond(
						ProtocolJson.encodeToString(FetchedKeyBundle.serializer(), bundle),
						HttpStatusCode.OK,
						headersOf(HttpHeaders.ContentType, "application/json"),
					)
				}
			}
		}
		val client = VeilClient("https://veil.test", engine, disk.openVault())
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		HistoryStore(disk.openVault()).append(bob, waiting)
		return client
	}

	/** Plays the server. For every message it remembers what was on Alice's disk at that moment. */
	private inner class FakeServer(private val accepts: Boolean) : FakeWebSocketSession() {
		val received = mutableListOf<SendMessage>()
		val savedAtThatMoment = mutableListOf<StoredMessage>()

		override suspend fun send(frame: Frame) {
			val text = (frame as Frame.Text).readText()
			val message = ProtocolJson.decodeFromString(ClientFrame.serializer(), text) as SendMessage
			received += message
			savedAtThatMoment += saved()
			serverSends(
				if (accepts) MessageAccepted(message.id)
				else ErrorFrame(message.id, ErrorCode.TOO_MANY_REQUESTS, retryable = true)
			)
		}
	}

	/** A connection to this server. It stops by itself at the end of the test. */
	private suspend fun TestScope.connectionTo(server: FakeServer): RelayClient {
		val relay = RelayClient(RelayConnection(server), messengerWith(newOwnKeys()), emptyHistory()) { _, _ -> }
		backgroundScope.launch { relay.run() }
		return relay
	}

	@Test
	fun aConfirmedMessageIsSavedAsSentAndLosesItsPayload() = runTest {
		val client = aliceWithAWaitingMessage(newOwnKeys().asFetchedBundle())
		val server = FakeServer(accepts = true)

		val result = client.transmit(bob, waiting, connectionTo(server))

		assertEquals<SendResult>(SendResult.Sent, result)
		assertEquals(waiting.id, server.received.single().id)
		assertEquals(bob, server.received.single().to)
		assertEquals(waiting.copy(sent = true), saved())
		assertNull(saved().payload, "nobody needs it any more")
	}

	@Test
	fun thePayloadIsSavedBeforeItLeaves() = runTest {
		val client = aliceWithAWaitingMessage(newOwnKeys().asFetchedBundle())
		val server = FakeServer(accepts = true)

		client.transmit(bob, waiting, connectionTo(server))

		// if the app crashes now, it can still send exactly the same message again
		val atThatMoment = server.savedAtThatMoment.single()
		assertEquals(server.received.single().payload, atThatMoment.payload)
		assertFalse(atThatMoment.sent, "the server didn't answer yet")
	}

	@Test
	fun aRefusedMessageIsNotSentAndKeepsItsPayload() = runTest {
		val client = aliceWithAWaitingMessage(newOwnKeys().asFetchedBundle())
		val server = FakeServer(accepts = false)
		val connection = connectionTo(server)

		assertFailsWith<RequestFailed> { client.transmit(bob, waiting, connection) }

		assertFalse(saved().sent)
		assertEquals(server.received.single().payload, assertNotNull(saved().payload))
	}

	@Test
	fun tryingAgainSendsTheSamePayloadSoBobSeesItOnce() = runTest {
		val bobKeys = newOwnKeys()
		val client = aliceWithAWaitingMessage(bobKeys.asFetchedBundle())
		val refusing = FakeServer(accepts = false)
		val firstConnection = connectionTo(refusing)
		assertFailsWith<RequestFailed> { client.transmit(bob, waiting, firstConnection) }

		val accepting = FakeServer(accepts = true)
		assertEquals<SendResult>(SendResult.Sent, client.transmit(bob, saved(), connectionTo(accepting)))

		assertEquals(refusing.received, accepting.received, "the same id and the same payload")
		assertEquals(1, bundleRequests)
		assertTrue(saved().sent)
		val bobsMessenger = messengerWith(bobKeys)
		assertEquals("hi Bob", bobsMessenger.receive(alice, refusing.received.single().payload)?.decodeToString())
		assertNull(bobsMessenger.receive(alice, accepting.received.single().payload), "Bob already has this one")
	}

	// ---- question 6: Bob's keys can't be used, so the message stays in the chat as not sent

	@Test
	fun badKeysSendNothingAndKeepTheMessage() = runTest {
		// a real signature, but made by someone else
		val someoneElses = newOwnKeys().asFetchedBundle().identityAgreementSignature
		val client = aliceWithAWaitingMessage(newOwnKeys().asFetchedBundle().copy(identityAgreementSignature = someoneElses))
		val server = FakeServer(accepts = true)

		assertEquals<SendResult>(SendResult.UntrustedKeys, client.transmit(bob, waiting, connectionTo(server)))

		assertEquals(emptyList(), server.received)
		assertEquals(waiting, saved())
	}

	@Test
	fun aSuiteThatTheAppDoesNotKnowNeedsANewerApp() = runTest {
		val client = aliceWithAWaitingMessage(newOwnKeys().asFetchedBundle().copy(suite = 99))
		val server = FakeServer(accepts = true)

		assertEquals<SendResult>(SendResult.NeedsNewerApp, client.transmit(bob, waiting, connectionTo(server)))

		assertEquals(emptyList(), server.received)
		assertEquals(waiting, saved())
	}

	@Test
	fun anUnknownContactSendsNothingAndLeavesNoChatBehind() = runTest {
		val client = aliceWithAWaitingMessage(bundle = null)
		val server = FakeServer(accepts = true)

		assertEquals<SendResult>(SendResult.UnknownContact, client.transmit(bob, waiting, connectionTo(server)))

		assertEquals(emptyList(), server.received)
		assertEquals(emptyList(), HistoryStore(disk.openVault()).latest(bob, 50))
	}
}
