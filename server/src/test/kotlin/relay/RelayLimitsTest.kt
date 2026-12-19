package relay

import com.spiritfenix.veil.protocol.Auth
import com.spiritfenix.veil.protocol.AuthOk
import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.ErrorCode
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.MAX_FRAME_BYTES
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
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import testModule

class RelayLimitsTest {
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
		val text = (incoming.receive() as Frame.Text).readText()
		return ProtocolJson.decodeFromString(ServerFrame.serializer(), text)
	}

	private suspend fun DefaultClientWebSocketSession.assertClosed() {
		withTimeout(5.seconds) {
			assertNull(incoming.receiveCatching().getOrNull(), "the server must close the connection")
		}
	}

	private suspend fun DefaultClientWebSocketSession.authenticate(token: String) {
		send(Frame.Text(ProtocolJson.encodeToString(ClientFrame.serializer(), Auth(id = "a1", token = token))))
		assertEquals(AuthOk(id = "a1"), nextFrame())
	}

	@Test
	fun aWrongProtocolVersionOnTheFirstFrameIsRejectedWithItsId() = testApplication {
		application { testModule() }
		sockets().webSocket("/ws") {
			send(Frame.Text("""{"type":"auth","v":2,"id":"a1","token":"x"}"""))
			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals(ErrorCode.WRONG_VERSION, reply.code)
			assertEquals("a1", reply.id)
			assertClosed()
		}
	}

	@Test
	fun aBinaryFirstFrameIsRejected() = testApplication {
		application { testModule() }
		sockets().webSocket("/ws") {
			send(Frame.Binary(true, byteArrayOf(1, 2, 3)))
			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals(ErrorCode.MALFORMED_FRAME, reply.code)
			assertClosed()
		}
	}

	@Test
	fun aClientThatNeverSendsAFrameIsDisconnected() = testApplication {
		application { testModule(authTimeout = 300.milliseconds) }
		sockets().webSocket("/ws") {
			assertClosed()
		}
	}

	@Test
	fun anOversizedFrameClosesTheConnection() = testApplication {
		application { testModule() }
		sockets().webSocket("/ws") {
			send(Frame.Text("x".repeat(MAX_FRAME_BYTES + 1)))
			assertClosed()
		}
	}

	@Test
	fun anAuthenticatedConnectionIsNotDisconnectedForBeingIdle() = testApplication {
		application { testModule(authTimeout = 300.milliseconds) }
		val alice = rest().register("alice")
		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			kotlinx.coroutines.delay(1000)
			assertTrue(isActive, "the timeout applies only to the first frame")
		}
	}

	@Test
	fun aBinaryFrameAfterAuthenticationClosesTheConnection() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")
		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			send(Frame.Binary(true, byteArrayOf(1, 2, 3)))
			assertTrue(nextFrame() is ErrorFrame)
			assertClosed()
		}
	}

	@Test
	fun aMalformedFrameAfterAuthenticationClosesTheConnection() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")
		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			send(Frame.Text("this is not json"))
			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals("", reply.id)
			assertClosed()
		}
	}

	@Test
	fun aWrongVersionAfterAuthenticationClosesTheConnection() = testApplication {
		application { testModule() }
		val alice = rest().register("alice")
		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			send(Frame.Text("""{"type":"message.ack","v":9,"id":"p1"}"""))
			val reply = nextFrame()
			assertTrue(reply is ErrorFrame)
			assertEquals(ErrorCode.WRONG_VERSION, reply.code)
			assertEquals("p1", reply.id)
			assertClosed()
		}
	}
}