package relay

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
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
import org.slf4j.LoggerFactory
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import MutableClock
import testModule

class RelaySendTest {
	private val start = Instant.parse("2026-12-20T10:00:00Z")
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

	private fun newId() = Uuid.random().toString()

	@Test
	fun aMessageIsDeliveredToAConnectedRecipient() = testApplication {
		val clock = MutableClock(start)
		application { testModule(clock = clock) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val client = sockets()
		val id = newId()

		client.webSocket("/ws") {
			val aliceSocket = this
			authenticate(alice.accessToken)
			client.webSocket("/ws") {
				authenticate(bob.accessToken)

				aliceSocket.sendFrame(SendMessage(id = id, to = "bob@server", payload = payload))

				assertEquals(MessageAccepted(id = id), aliceSocket.nextFrame())
				assertEquals(
					MessageDeliver(
						id = id,
						from = "alice@server",
						timestampMillis = start.toEpochMilli(),
						payload = payload,
						ephemeral = false,
					),
					nextFrame(),
				)
			}
		}
	}

	@Test
	fun aMessageToAnOfflineRecipientIsQueuedNotLost() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		rest.register("bob")
		val id = newId()

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(SendMessage(id = id, to = "bob@server", payload = payload))
			assertEquals(MessageAccepted(id = id), nextFrame())
		}

		val pending = queue.pending(users.findUser("bob")!!.uuid)
		assertEquals(1, pending.size)
		assertEquals(Uuid.parse(id), pending.single().id)
		assertEquals(users.findUser("alice")!!.uuid, pending.single().senderId)
		assertEquals(payload, pending.single().payload)
	}

	@Test
	fun theSenderGetsTheSameAnswerWhetherTheRecipientIsOnlineOrNot() = testApplication {
		application { testModule() }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		rest.register("carol")
		val client = sockets()
		val toOnline = newId()
		val toOffline = newId()

		client.webSocket("/ws") {
			val aliceSocket = this
			authenticate(alice.accessToken)
			client.webSocket("/ws") {
				authenticate(bob.accessToken)

				aliceSocket.sendFrame(SendMessage(id = toOnline, to = "bob@server", payload = payload))
				aliceSocket.sendFrame(SendMessage(id = toOffline, to = "carol@server", payload = payload))

				assertEquals(MessageAccepted(id = toOnline), aliceSocket.nextFrame())
				assertEquals(MessageAccepted(id = toOffline), aliceSocket.nextFrame())
			}
		}
	}

	@Test
	fun messagesToUnresolvableRecipientsAreAcceptedAndDroppedAndTheConnectionStaysOpen() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val alice = rest().register("alice")
		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)

			for (handle in listOf("nobody@server", "alice@other", "garbage", "a@b@server", "")) {
				val id = newId()
				sendFrame(SendMessage(id = id, to = handle, payload = payload))
				assertEquals(MessageAccepted(id = id), nextFrame(), "recipient: '$handle'")
			}

			val id = newId()
			sendFrame(SendMessage(id = id, to = "alice@server", payload = payload))
			assertEquals(MessageAccepted(id = id), nextFrame())
		}

		assertEquals(1, queue.pending(users.findUser("alice")!!.uuid).size, "only the message to a real user was queued")
	}

	@Test
	fun anEphemeralMessageIsPushedButNeverQueued() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val client = sockets()
		val id = newId()

		client.webSocket("/ws") {
			val aliceSocket = this
			authenticate(alice.accessToken)
			client.webSocket("/ws") {
				authenticate(bob.accessToken)

				aliceSocket.sendFrame(SendMessage(id = id, to = "bob@server", ephemeral = true, payload = payload))

				assertEquals(MessageAccepted(id = id), aliceSocket.nextFrame())
				val delivered = nextFrame()
				assertTrue(delivered is MessageDeliver)
				assertTrue(delivered.ephemeral)
				assertEquals(id, delivered.id)
			}
		}

		assertEquals(emptyList(), queue.pending(users.findUser("bob")!!.uuid))
	}

	@Test
	fun anEphemeralMessageToAnOfflineRecipientIsAcceptedAndDropped() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		rest.register("bob")
		val id = newId()

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(SendMessage(id = id, to = "bob@server", ephemeral = true, payload = payload))
			assertEquals(MessageAccepted(id = id), nextFrame())
		}

		assertEquals(emptyList(), queue.pending(users.findUser("bob")!!.uuid))
	}

	@Test
	fun aRepeatedIdIsAcceptedAgainButQueuedOnce() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		rest.register("bob")
		val id = newId()

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			repeat(2) {
				sendFrame(SendMessage(id = id, to = "bob@server", payload = payload))
				assertEquals(MessageAccepted(id = id), nextFrame())
			}
		}

		assertEquals(1, queue.pending(users.findUser("bob")!!.uuid).size)
	}

	@Test
	fun aFullQueueIsARetryableErrorAndTheConnectionStaysOpen() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue(maxPerRecipient = 1)
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		rest.register("bob")
		val first = newId()
		val second = newId()

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)

			sendFrame(SendMessage(id = first, to = "bob@server", payload = payload))
			assertEquals(MessageAccepted(id = first), nextFrame())

			sendFrame(SendMessage(id = second, to = "bob@server", payload = payload))
			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals(second, reply.id)
			assertEquals(ErrorCode.TOO_MANY_REQUESTS, reply.code)
			assertTrue(reply.retryable)

			sendFrame(SendMessage(id = first, to = "bob@server", payload = payload))
			assertEquals(MessageAccepted(id = first), nextFrame(), "a retry of the queued message is still fine")
		}

		assertEquals(listOf(Uuid.parse(first)), queue.pending(users.findUser("bob")!!.uuid).map { it.id })
	}

	@Test
	fun anIdThatIsNotAUuidIsRejectedAndTheConnectionClosed() = testApplication {
		val users = InMemoryUserRepository()
		val queue = InMemoryMessageQueue()
		application { testModule(users = users, queue = queue) }
		val rest = rest()
		val alice = rest.register("alice")
		rest.register("bob")

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(SendMessage(id = "1", to = "bob@server", payload = payload))

			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals("1", reply.id)
			assertEquals(ErrorCode.MALFORMED_FRAME, reply.code)
			assertClosed()
		}

		assertEquals(emptyList(), queue.pending(users.findUser("bob")!!.uuid))
	}

	@Test
	fun aSecondAuthFrameIsAProtocolViolation() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			sendFrame(Auth(id = "a2", token = alice.accessToken))

			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals("a2", reply.id)
			assertClosed()
		}
	}

	@Test
	fun messageContentNeverReachesTheLog() = testApplication {
		application { testModule() }
		val rest = rest()
		val alice = rest.register("alice")
		val bob = rest.register("bob")
		val client = sockets()
		val secret = Payload(PayloadHeader(n = 0, suite = 1), ct = "SECRET-CT-123")
		val logger = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
		val appender = ListAppender<ILoggingEvent>()
		appender.start()
		logger.addAppender(appender)
		try {
			client.webSocket("/ws") {
				val aliceSocket = this
				authenticate(alice.accessToken)
				client.webSocket("/ws") {
					authenticate(bob.accessToken)
					aliceSocket.sendFrame(SendMessage(id = newId(), to = "bob@server", payload = secret))
					aliceSocket.nextFrame()
					nextFrame()
					aliceSocket.sendFrame(SendMessage(id = "not-a-uuid", to = "bob@server", payload = secret))
					aliceSocket.nextFrame()
				}
			}
		} finally {
			logger.detachAppender(appender)
			appender.stop()
		}

		for (event in appender.list) {
			val text = event.formattedMessage + (event.throwableProxy?.let { ThrowableProxyUtil.asString(it) } ?: "")
			assertFalse("SECRET-CT-123" in text, "message content leaked in log: $text")
		}
	}
}
