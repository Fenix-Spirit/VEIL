package auth

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.auth.*
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.*
import kotlin.uuid.Uuid

class RegisterWiringTest {
	private val password = "PW-test-123"

	private fun request(username: String) = RegisterRequest(
		username = username,
		password = password,
		keyBundle = KeyBundle("sig", "agree", "agreeSig", SignedPrekey(1, "spk", "spkSig"), listOf(OneTimePrekey(1, "opk")), 1),
		termsVersion = 1,
		ageConfirmed = true,
	)

	private fun ApplicationTestBuilder.jsonClient(): HttpClient =
		createClient { install(ContentNegotiation) { json(ProtocolJson) } }

	private suspend fun HttpClient.register(username: String) =
		post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(request(username))
		}

	@Test
	fun newUserIsCreatedWithItsCanonicalName() = testApplication {
		val users = InMemoryUserRepository()
		application { testModule(users) }
		val client = jsonClient()

		assertEquals(HttpStatusCode.Created, client.register("Alice").status)
		assertNotNull(users.findUser("alice"))
	}

	@Test
	fun takenUsernameIsAConflict() = testApplication {
		application { testModule() }
		val client = jsonClient()

		assertEquals(HttpStatusCode.Created, client.register("alice").status)
		val second = client.register("alice")
		assertEquals(HttpStatusCode.Conflict, second.status)
		assertEquals("", second.bodyAsText())
	}

	@Test
	fun usernamesDifferingOnlyInCaseAreTheSame() = testApplication {
		application { testModule() }
		val client = jsonClient()

		assertEquals(HttpStatusCode.Created, client.register("Alice").status)
		assertEquals(HttpStatusCode.Conflict, client.register("aLiCe").status)
	}

	@Test
	fun invalidUsernameIsABadRequestAndCreatesNothing() = testApplication {
		val users = InMemoryUserRepository()
		application { testModule(users) }
		val client = jsonClient()

		for (bad in listOf("a@b", "ab", "ali ce", "alicé")) {
			val response = client.register(bad)
			assertEquals(HttpStatusCode.BadRequest, response.status, "username: $bad")
			assertEquals("", response.bodyAsText(), "username: $bad")
		}
		assertEquals(null, users.findUser("ab"))
	}

	@Test
	fun thePasswordIsStoredOnlyAsAVerifiableHash() = testApplication {
		val users = InMemoryUserRepository()
		application { testModule(users) }
		val client = jsonClient()

		client.register("alice")
		val stored = users.findUser("alice")
		assertNotNull(stored)
		assertFalse(password in stored.passwordHash)
		assertTrue(testHasher.verify(password, stored.passwordHash))
		assertFalse(testHasher.verify("another password", stored.passwordHash))
	}

	@Test
	fun handleUsesTheCanonicalName() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val auth = client.register("Alice").body<AuthResponse>()
		assertEquals("alice@server", auth.handle)
	}

	@Test
	fun invalidUsernameCostsNoHash() = testApplication {
		val hasher = CountingHasher()
		application { testModule(hasher = hasher) }
		jsonClient().register("a@b")
		assertEquals(0, hasher.hashes.get())
	}

	@Test
	fun takenUsernameStillCostsAHash() = testApplication {
		val hasher = CountingHasher()
		application { testModule(hasher = hasher) }
		val client = jsonClient()
		client.register("alice")
		client.register("alice")
		assertEquals(2, hasher.hashes.get())
	}
	@Test
	fun registrationReturnsRealTokensStoredAsHashes() = testApplication {
		val sessions = InMemorySessionRepository()
		application { testModule(sessions = sessions) }

		val auth = jsonClient().register("Alice").body<AuthResponse>()

		assertNotEquals("a12345", auth.accessToken)
		assertNotNull(sessions.findByAccessHash(tokenHash(auth.accessToken)))
		Uuid.parse(auth.deviceId)
	}

	@Test
	fun aRegisteredUserCanLogInWithTheSamePassword() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice")

		val response = client.post("/v1/auth/login") {
			contentType(ContentType.Application.Json)
			setBody(LoginRequest(username = "alice", password = password))
		}
		assertEquals(HttpStatusCode.OK, response.status)
	}
}