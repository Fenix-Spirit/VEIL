package relay

import com.spiritfenix.veil.protocol.Ack
import com.spiritfenix.veil.protocol.Auth
import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.ErrorCode
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.MessageAccepted
import com.spiritfenix.veil.protocol.MessageDeliver
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.SendMessage
import com.spiritfenix.veil.protocol.ServerFrame
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import testModule

/**
 * The server never answers an ack, so these tests use a "barrier": after the ack, the same
 * connection sends a message and waits for its `message.accepted`. Frames on one connection are
 * handled in order, so once that answer arrives the ack has certainly been processed.
 */
class RelayAckTest {
	private val payload = Payload(PayloadHeader(n = 0, suite = 1), ct = "AAEC")

	private fun bundle() = KeyBundle(
		"sigkey", "agreekey", "agreesig",
		SignedPrekey(1, "signedprekey", "signedprekeysig"),
		listOf(OneTimePrekey(1, "opk1")),
		1,
	)

	private fun ApplicationTestBuilder.rest(): HttpClient =
		createClient { install(ContentNegotiation) { json(ProtocolJson) } }

	private fun ApplicationTestBuilder.sockets(): HttpClient =
		createClient { install(WebSockets) }

	private suspend fun HttpClient.register(username: String): AuthResponse =
		post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(RegisterRequest(username, "correct horse", bundle(), 1, true))
		}.body()

	private suspend fun DefaultClientWebSocketSession.nextFrame(): ServerFrame {
		val text = withTimeout(5.seconds) { (incoming.receive() as Frame.Text).readText() }
		return ProtocolJson.decodeFromString(ServerFrame.serializer(), text)
	}

	private suspend fun DefaultClientWebSocketSession.assertClosed() {
		withTimeout(5.seconds) {
			assertNull(incoming.receiveCatching().getOrNull(), "the server must close the connection")
		}
	}

	private suspend fun DefaultClientWebSocketSession.sendFrame(frame: ClientFrame) {
		send(Frame.Text(ProtocolJson.encodeToString(ClientFrame.serializer(), frame)))
	}

	private suspend fun DefaultClientWebSocketSession.authenticate(token: String) {
		sendFrame(Auth(id = "a1", token = token))
		nextFrame()
	}

	/** Sends a throwaway message and waits for its acceptance, so every earlier frame has been handled. */
	private suspend fun DefaultClientWebSocketSession.barrier(to: String) {
		val id = Uuid.random().toString()
		sendFrame(SendMessage(id = id, to = to, payload = payload))
		assertEquals(MessageAccepted(id = id), nextFrame())
	}

	private fun newId() = Uuid.random().toString()

	@Test
	fun aDeliveredMessageStaysQueuedUntilItIsAcknowledged() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val bobId = users.findUser("bob")!!.uuid
		val client = sockets()
		val id = newId()

		client.webSocket("/ws") {
			val aliceSocket = this
			authenticate(alice.accessToken)
			client.webSocket("/ws") {
				authenticate(bob.accessToken)

				aliceSocket.sendFrame(SendMessage(id = id, to = "bob@server", payload = payload))
				aliceSocket.nextFrame()
				assertTrue(nextFrame() is MessageDeliver)

				assertEquals(1, queue.pending(bobId).size, "delivered live, but not yet acknowledged")

				sendFrame(Ack(id = id))
				barrier(to = "nobody@server")

				assertEquals(emptyList(), queue.pending(bobId), "the ack deletes it")
			}
		}
	}

	@Test
	fun onlyTheRecipientCanAcknowledgeAMessage() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		rest.register("bob")
		val carol = rest.register("carol")
		val bobId = users.findUser("bob")!!.uuid
		val client = sockets()
		val id = newId()

		client.webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(SendMessage(id = id, to = "bob@server", payload = payload))
			nextFrame()

			sendFrame(Ack(id = id))
			barrier(to = "nobody@server")
		}

		client.webSocket("/ws") {
			authenticate(carol.accessToken)
			sendFrame(Ack(id = id))
			barrier(to = "nobody@server")
		}

		assertEquals(listOf(Uuid.parse(id)), queue.pending(bobId).map { it.id }, "neither the sender nor a third user can delete it")
	}

	@Test
	fun acknowledgingAnUnknownIdIsHarmlessAndTheConnectionStaysOpen() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(Ack(id = newId()))
			barrier(to = "nobody@server")
		}
	}

	@Test
	fun acknowledgingTwiceIsHarmless() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val bobId = users.findUser("bob")!!.uuid
		val client = sockets()
		val id = newId()

		client.webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(SendMessage(id = id, to = "bob@server", payload = payload))
			nextFrame()
		}
		client.webSocket("/ws") {
			authenticate(bob.accessToken)
			assertEquals(id, (nextFrame() as MessageDeliver).id, "the waiting message is delivered on connect")
			sendFrame(Ack(id = id))
			sendFrame(Ack(id = id))
			barrier(to = "nobody@server")
		}

		assertEquals(emptyList(), queue.pending(bobId))
	}

	@Test
	fun anAckWhoseIdIsNotAUuidIsRejectedAndTheConnectionClosed() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(Ack(id = "not-a-uuid"))

			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals("not-a-uuid", reply.id)
			assertEquals(ErrorCode.MALFORMED_FRAME, reply.code)
			assertClosed()
		}
	}
}
