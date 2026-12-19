package relay

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import com.spiritfenix.veil.protocol.Ack
import com.spiritfenix.veil.protocol.Auth
import com.spiritfenix.veil.protocol.AuthOk
import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.ServerFrame
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid
import testModule

class RelayAuthTest {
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

	private fun json(frame: ClientFrame) = ProtocolJson.encodeToString(ClientFrame.serializer(), frame)

	private suspend fun DefaultClientWebSocketSession.nextFrame(): ServerFrame {
		val text = (incoming.receive() as Frame.Text).readText()
		return ProtocolJson.decodeFromString(ServerFrame.serializer(), text)
	}

	private suspend fun DefaultClientWebSocketSession.assertClosed() {
		assertNull(incoming.receiveCatching().getOrNull(), "the server must close the connection")
	}

	@Test
	fun aValidTokenGetsAuthOk() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")

		sockets().webSocket("/ws") {
			send(Frame.Text(json(Auth(id = "a1", token = alice.accessToken))))
			assertEquals(AuthOk(id = "a1"), nextFrame())
		}
	}

	@Test
	fun aGarbageTokenGetsAnErrorAndTheSocketCloses() = testApplication {
		application { testModule() }

		sockets().webSocket("/ws") {
			send(Frame.Text(json(Auth(id = "a1", token = "garbage"))))
			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals("a1", reply.id)
			assertFalse(reply.retryable)
			assertClosed()
		}
	}

	@Test
	fun aRevokedTokenCannotOpenASocket() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")
		rest().post("/v1/auth/logout") { bearerAuth(alice.accessToken) }

		sockets().webSocket("/ws") {
			send(Frame.Text(json(Auth(id = "a1", token = alice.accessToken))))
			assertTrue(nextFrame() is ErrorFrame)
			assertClosed()
		}
	}

	@Test
	fun theFirstFrameMustBeAuth() = testApplication {
		application { testModule() }

		sockets().webSocket("/ws") {
			send(Frame.Text(json(Ack(id = Uuid.random().toString()))))
			assertTrue(nextFrame() is ErrorFrame)
			assertClosed()
		}
	}

	@Test
	fun aBinaryFirstFrameClosesWithPolicyViolation() = testApplication {
		application { testModule() }

		sockets().webSocket("/ws") {
			send(Frame.Binary(true, byteArrayOf(1)))
			assertTrue(closeReason.await()?.code == CloseReason.Codes.VIOLATED_POLICY.code)
		}
	}

	@Test
	fun textThatIsNotAFrameGetsAnErrorAndTheSocketCloses() = testApplication {
		application { testModule() }

		sockets().webSocket("/ws") {
			send(Frame.Text("this is not json"))
			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals("", reply.id)
			assertClosed()
		}
	}

	@Test
	fun aMalformedFrameNeverReachesTheLog() = testApplication {
		application { testModule() }
		val logger = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
		val appender = ListAppender<ILoggingEvent>()
		appender.start()
		logger.addAppender(appender)
		try {
			sockets().webSocket("/ws") {
				send(Frame.Text("""{"type":"auth","id":"a1","token":PW-secret-123}"""))
				nextFrame()
				assertClosed()
			}
		} finally {
			logger.detachAppender(appender)
			appender.stop()
		}

		assertTrue(appender.list.isNotEmpty(), "the rejection itself should be logged")
		for (event in appender.list) {
			val text = event.formattedMessage + (event.throwableProxy?.let { ThrowableProxyUtil.asString(it) } ?: "")
			assertFalse("PW-secret-123" in text, "secret leaked in log: $text")
		}
	}
}