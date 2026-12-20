package relay

import com.spiritfenix.veil.protocol.Ack
import com.spiritfenix.veil.protocol.Auth
import com.spiritfenix.veil.protocol.AuthOk
import com.spiritfenix.veil.protocol.ClientFrame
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
import com.spiritfenix.veil.server.relay.QueuedMessage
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
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import MutableClock
import testModule

class RelayPendingTest {
	private val start = Instant.parse("2026-12-20T10:00:00Z")

	private fun payload(n: Int) = Payload(PayloadHeader(n = n, suite = 1), ct = "CT$n")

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

	private suspend fun DefaultClientWebSocketSession.sendFrame(frame: ClientFrame) {
		send(Frame.Text(ProtocolJson.encodeToString(ClientFrame.serializer(), frame)))
	}

	/** Authenticates and checks that auth.ok is the very first frame, before anything that was waiting. */
	private suspend fun DefaultClientWebSocketSession.authenticate(token: String) {
		sendFrame(Auth(id = "a1", token = token))
		assertEquals(AuthOk(id = "a1"), nextFrame())
	}

	/** Sends a throwaway message and checks its acceptance is the next frame: nothing else was waiting. */
	private suspend fun DefaultClientWebSocketSession.assertNothingWaiting() {
		val id = Uuid.random().toString()
		sendFrame(SendMessage(id = id, to = "nobody@server", payload = payload(0)))
		assertEquals(MessageAccepted(id = id), nextFrame(), "no other frame should arrive first")
	}

	private suspend fun HttpClient.sendWhileRecipientIsOffline(token: String, to: String, count: Int, clock: MutableClock): List<String> {
		val ids = (1..count).map { Uuid.random().toString() }
		webSocket("/ws") {
			authenticate(token)
			ids.forEachIndexed { index, id ->
				sendFrame(SendMessage(id = id, to = to, payload = payload(index + 1)))
				assertEquals(MessageAccepted(id = id), nextFrame())
				clock.advance(Duration.ofSeconds(1))
			}
		}
		return ids
	}

	@Test
	fun waitingMessagesAreDeliveredOnConnectOldestFirstAfterAuthOk() = testApplication {
		val clock = MutableClock(start)
		application { testModule(clock = clock) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val client = sockets()
		val ids = client.sendWhileRecipientIsOffline(alice.accessToken, "bob@server", 3, clock)

		client.webSocket("/ws") {
			authenticate(bob.accessToken)
			ids.forEachIndexed { index, id ->
				assertEquals(
					MessageDeliver(
						id = id,
						from = "alice@server",
						timestampMillis = start.plusSeconds(index.toLong()).toEpochMilli(),
						payload = payload(index + 1),
						ephemeral = false,
					),
					nextFrame(),
				)
			}
			assertNothingWaiting()
		}
	}

	@Test
	fun unacknowledgedMessagesAreDeliveredAgainOnTheNextConnection() = testApplication {
		val clock = MutableClock(start)
		application { testModule(clock = clock) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val client = sockets()
		val ids = client.sendWhileRecipientIsOffline(alice.accessToken, "bob@server", 1, clock)

		repeat(2) {
			client.webSocket("/ws") {
				authenticate(bob.accessToken)
				assertEquals(ids.single(), (nextFrame() as MessageDeliver).id)
			}
		}
	}

	@Test
	fun acknowledgedMessagesAreNotDeliveredAgain() = testApplication {
		val clock = MutableClock(start)
		application { testModule(clock = clock) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val client = sockets()
		val ids = client.sendWhileRecipientIsOffline(alice.accessToken, "bob@server", 2, clock)

		client.webSocket("/ws") {
			authenticate(bob.accessToken)
			repeat(2) { sendFrame(Ack(id = (nextFrame() as MessageDeliver).id)) }
			assertNothingWaiting()
		}

		client.webSocket("/ws") {
			authenticate(bob.accessToken)
			assertNothingWaiting()
		}
		assertEquals(2, ids.size)
	}

	@Test
	fun aUserReceivesOnlyTheirOwnWaitingMessages() = testApplication {
		val clock = MutableClock(start)
		application { testModule(clock = clock) }
		val rest = rest()
		val alice = rest.register("alice")
		rest.register("bob")
		val carol = rest.register("carol")
		val client = sockets()
		client.sendWhileRecipientIsOffline(alice.accessToken, "bob@server", 2, clock)

		client.webSocket("/ws") {
			authenticate(carol.accessToken)
			assertNothingWaiting()
		}
	}

	@Test
	fun messagesFromSeveralSendersArriveInTheOrderTheServerReceivedThem() = testApplication {
		val clock = MutableClock(start)
		application { testModule(clock = clock) }
		val rest = rest()
		val alice = rest.register("alice")
		val carol = rest.register("carol")
		val bob = rest.register("bob")
		val client = sockets()
		val fromAlice = client.sendWhileRecipientIsOffline(alice.accessToken, "bob@server", 1, clock)
		val fromCarol = client.sendWhileRecipientIsOffline(carol.accessToken, "bob@server", 1, clock)

		client.webSocket("/ws") {
			authenticate(bob.accessToken)
			val first = nextFrame() as MessageDeliver
			val second = nextFrame() as MessageDeliver
			assertEquals(fromAlice.single() to "alice@server", first.id to first.from)
			assertEquals(fromCarol.single() to "carol@server", second.id to second.from)
		}
	}

	@Test
	fun aMessageFromASenderWhoNoLongerExistsIsDroppedAndTheOthersStillArrive() = testApplication {
		val clock = MutableClock(start)
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue, clock = clock) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val bobId = users.findUser("bob")!!.uuid
		val client = sockets()

		// A message whose sender id belongs to nobody, as if that account had been deleted after sending.
		val orphan = Uuid.random()
		queue.enqueue(QueuedMessage(orphan, Uuid.random(), bobId, payload(9), start.minusSeconds(60)))
		val fromAlice = client.sendWhileRecipientIsOffline(alice.accessToken, "bob@server", 1, clock)

		client.webSocket("/ws") {
			authenticate(bob.accessToken)
			assertEquals(fromAlice.single(), (nextFrame() as MessageDeliver).id, "the orphan is skipped, alice's message still arrives")
			assertNothingWaiting()
		}

		assertEquals(listOf(Uuid.parse(fromAlice.single())), queue.pending(bobId).map { it.id }, "the orphan was removed from the queue")
	}
}
