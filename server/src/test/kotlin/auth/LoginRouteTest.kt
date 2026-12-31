package auth

import CountingHasher
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.server.auth.InMemorySessionRepository
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.tokenHash
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import kotlinx.coroutines.runBlocking
import testHasher
import testModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.uuid.Uuid

class LoginRouteTest {
	private fun seededUsers() = InMemoryUserRepository().also { users ->
		runBlocking { users.createUser("alice", testHasher.hash("correct horse")) }
	}

	private fun ApplicationTestBuilder.jsonClient(): HttpClient =
		createClient { install(ContentNegotiation) { json(ProtocolJson) } }

	private suspend fun HttpClient.login(username: String, password: String, deviceId: String? = null) =
		post("/v1/auth/login") {
			contentType(ContentType.Application.Json)
			setBody(LoginRequest(username = username, password = password, deviceId = deviceId))
		}

	@Test
	fun correctCredentialsReturnRealTokensThatAreStoredAsHashes() = testApplication {
		val sessions = InMemorySessionRepository()
		application { testModule(users = seededUsers(), sessions = sessions) }

		val response = jsonClient().login("alice", "correct horse")
		assertEquals(HttpStatusCode.OK, response.status)
		val auth = response.body<AuthResponse>()
		assertEquals("alice@server", auth.handle)
		assertEquals(900L, auth.expiresInSeconds)
		assertNotEquals(auth.accessToken, auth.refreshToken)
		assertNotNull(sessions.findByAccessHash(tokenHash(auth.accessToken)))
	}

	@Test
	fun theUsernameIsNormalisedAtLogin() = testApplication {
		application { testModule(users = seededUsers()) }
		assertEquals(HttpStatusCode.OK, jsonClient().login("ALICE", "correct horse").status)
	}

	@Test
	fun everyFailureLooksTheSame() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()

		val failures = listOf(
			client.login("alice", "wrong horse"),
			client.login("nobody", "correct horse"),
			client.login("a@b", "correct horse"),
		)
		val shapes = failures.map { response ->
			val headers = response.headers.entries()
				.filter { it.key != "Date" }
				.associate { it.key to it.value }
			Triple(response.status, response.bodyAsText(), headers)
		}
		assertEquals(HttpStatusCode.Unauthorized, shapes.first().first)
		assertEquals("", shapes.first().second)
		assertEquals(1, shapes.toSet().size, "the three failures must be indistinguishable")
	}

	// the length rule is for registering only: login tries whatever was typed
	@Test
	fun aShortPasswordIsJustAWrongPassword() = testApplication {
		application { testModule(users = seededUsers()) }
		assertEquals(HttpStatusCode.Unauthorized, jsonClient().login("alice", "abc").status)
	}

	@Test
	fun anUnknownUserStillCostsOneVerify() = testApplication {
		val counting = CountingHasher()
		application { testModule(users = seededUsers(), hasher = counting) }
		jsonClient().login("nobody", "whatever")
		assertEquals(1, counting.verifies.get())
	}

	@Test
	fun aSuppliedDeviceIdIsKeptAndAMissingOneIsGenerated() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()

		val device = Uuid.random()
		val kept = client.login("alice", "correct horse", device.toString()).body<AuthResponse>()
		assertEquals(device.toString(), kept.deviceId)

		val generated = client.login("alice", "correct horse").body<AuthResponse>()
		Uuid.parse(generated.deviceId) // throws if it is not a valid UUID
	}

	@Test
	fun aMalformedDeviceIdIsABadRequest() = testApplication {
		application { testModule(users = seededUsers()) }
		val response = jsonClient().login("alice", "correct horse", "not-a-uuid")
		assertEquals(HttpStatusCode.BadRequest, response.status)
		assertEquals("", response.bodyAsText())
	}

	@Test
	fun theHandleUsesTheCanonicalName() = testApplication {
		application { testModule(users = seededUsers()) }
		val auth = jsonClient().login("ALICE", "correct horse").body<AuthResponse>()
		assertEquals("alice@server", auth.handle)
	}
}