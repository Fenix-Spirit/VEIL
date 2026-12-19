package relay

import com.spiritfenix.veil.protocol.Auth
import com.spiritfenix.veil.protocol.AuthOk
import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.ServerFrame
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.relay.ConnectionRegistry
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import testModule

class RelayConnectionTest {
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

	private suspend fun HttpClient.login(username: String, deviceId: String?): AuthResponse =
		post("/v1/auth/login") {
			contentType(ContentType.Application.Json)
			setBody(LoginRequest(username = username, password = "correct horse", deviceId = deviceId))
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

	private suspend fun eventually(description: String, check: suspend () -> Boolean) {
		repeat(50) {
			if (check()) return
			delay(100)
		}
		throw AssertionError("did not happen within 5 seconds: $description")
	}

	@Test
	fun aConnectionIsRegisteredAfterAuthenticationAndForgottenWhenItCloses() = testApplication {
		val users = InMemoryUserRepository()
		val registry = ConnectionRegistry()
		application { testModule(users = users, registry = registry) }
		val alice = rest().register("alice")
		val aliceId = users.findUser("alice")!!.uuid

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			assertNotNull(registry.find(aliceId))
		}

		eventually("the connection is removed after the client disconnects") { registry.find(aliceId) == null }
	}

	@Test
	fun theRegisteredConnectionKnowsItsSessionAndDevice() = testApplication {
		val users = InMemoryUserRepository()
		val registry = ConnectionRegistry()
		application { testModule(users = users, registry = registry) }
		val client = rest()
		client.register("alice")
		val device = Uuid.random()
		val session = client.login("alice", device.toString())
		val aliceId = users.findUser("alice")!!.uuid

		sockets().webSocket("/ws") {
			authenticate(session.accessToken)
			assertEquals(device, registry.find(aliceId)!!.deviceId)
		}
	}

	@Test
	fun aFailedAuthenticationNeverRegistersAnything() = testApplication {
		val users = InMemoryUserRepository()
		val registry = ConnectionRegistry()
		application { testModule(users = users, registry = registry) }
		rest().register("alice")
		val aliceId = users.findUser("alice")!!.uuid

		sockets().webSocket("/ws") {
			send(Frame.Text(ProtocolJson.encodeToString(ClientFrame.serializer(), Auth(id = "a1", token = "garbage"))))
			assertTrue(nextFrame() is ErrorFrame)
			assertClosed()
		}

		assertNull(registry.find(aliceId))
	}

	@Test
	fun aNewConnectionReplacesAndClosesTheOldOne() = testApplication {
		val users = InMemoryUserRepository()
		val registry = ConnectionRegistry()
		application { testModule(users = users, registry = registry) }
		val alice = rest().register("alice")
		val aliceId = users.findUser("alice")!!.uuid
		val client = sockets()

		client.webSocket("/ws") {
			val first = this
			authenticate(alice.accessToken)
			val firstConnection = registry.find(aliceId)

			client.webSocket("/ws") {
				authenticate(alice.accessToken)

				first.assertClosed()
				val current = registry.find(aliceId)
				assertNotNull(current)
				assertTrue(current !== firstConnection, "the registry now holds the new connection")
				delay(500)
				assertTrue(isActive, "the newest connection stays open")
			}
		}
	}

	@Test
	fun theOldConnectionClosingDoesNotRemoveTheNewOne() = testApplication {
		val users = InMemoryUserRepository()
		val registry = ConnectionRegistry()
		application { testModule(users = users, registry = registry) }
		val alice = rest().register("alice")
		val aliceId = users.findUser("alice")!!.uuid
		val client = sockets()

		client.webSocket("/ws") {
			val first = this
			authenticate(alice.accessToken)
			client.webSocket("/ws") {
				authenticate(alice.accessToken)
				first.assertClosed()
				delay(500)
				assertNotNull(registry.find(aliceId), "the old connection's cleanup must not unregister its successor")
			}
		}
	}

	@Test
	fun theServerCanPushAFrameThroughTheRegisteredConnection() = testApplication {
		val users = InMemoryUserRepository()
		val registry = ConnectionRegistry()
		application { testModule(users = users, registry = registry) }
		val alice = rest().register("alice")
		val aliceId = users.findUser("alice")!!.uuid

		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)

			assertTrue(registry.find(aliceId)!!.send(AuthOk(id = "pushed")))

			assertEquals(AuthOk(id = "pushed"), nextFrame())
		}
	}

	@Test
	fun pushingToAClosedConnectionReturnsFalseAndNeverThrows() = testApplication {
		val users = InMemoryUserRepository()
		val registry = ConnectionRegistry()
		application { testModule(users = users, registry = registry) }
		val alice = rest().register("alice")
		val aliceId = users.findUser("alice")!!.uuid

		var connection: com.spiritfenix.veil.server.relay.Connection? = null
		sockets().webSocket("/ws") {
			authenticate(alice.accessToken)
			connection = registry.find(aliceId)
		}

		eventually("pushing to the disconnected client reports failure") {
			!connection!!.send(AuthOk(id = "late"))
		}
	}
}
