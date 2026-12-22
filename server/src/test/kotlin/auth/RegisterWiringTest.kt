package auth

import CountingHasher
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.auth.*
import com.spiritfenix.veil.server.keys.InMemoryKeyDirectory
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import testHasher
import testModule
import kotlin.test.*
import kotlin.uuid.Uuid

class RegisterWiringTest {
	private val password = "PW-test-123"

	private fun request(username: String) = RegisterRequest(
		username = username,
		password = password,
		keyBundle = KeyBundle("sig", "agree", "agreeSig", SignedPrekey(1, "spk", "spkSig"), listOf(OneTimePrekey(1, "opk")), 1),
		termsVersion = CURRENT_TERMS_VERSION,
		ageConfirmed = true,
	)

	private fun ApplicationTestBuilder.jsonClient(): HttpClient =
		createClient { install(ContentNegotiation) { json(ProtocolJson) } }

	private suspend fun HttpClient.register(username: String) =
		post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(request(username))
		}
	private suspend fun HttpClient.registerRaw(body: RegisterRequest): HttpResponse =
		post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(body)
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

	@Test
	fun registrationPublishesTheKeyBundle() = testApplication {
		val users = InMemoryUserRepository()
		val keys = InMemoryKeyDirectory()
		application { testModule(users = users, keys = keys) }

		jsonClient().register("Alice")

		val user = assertNotNull(users.findUser("alice"))
		val fetched = assertNotNull(keys.fetch(user.uuid))
		val sent = request("alice").keyBundle
		assertEquals(sent.identitySigningKey, fetched.identitySigningKey)
		assertEquals(sent.identityAgreementKey, fetched.identityAgreementKey)
		assertEquals(sent.signedPrekey, fetched.signedPrekey)
		assertEquals(sent.suite, fetched.suite)
		assertEquals(sent.oneTimePrekeys, fetched.oneTimePrekeys)
	}

	@Test
	fun anUnacceptableBundleIsABadRequestAndCreatesNothingAndCostsNoHash() = testApplication {
		val users = InMemoryUserRepository()
		val hasher = CountingHasher()
		application { testModule(users = users, hasher = hasher) }

		val good = request("alice")
		val bad = good.copy(keyBundle = good.keyBundle.copy(identitySigningKey = "not a valid key!"))
		val response = jsonClient().post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(bad)
		}

		assertEquals(HttpStatusCode.BadRequest, response.status)
		assertEquals("", response.bodyAsText())
		assertNull(users.findUser("alice"))
		assertEquals(0, hasher.hashes.get())
	}

	@Test
	fun registrationWithoutAgeConfirmationIsRefusedBeforeAnyWork() = testApplication {
		val users = InMemoryUserRepository()
		val hasher = CountingHasher()
		application { testModule(users = users, hasher = hasher) }

		val response = jsonClient().registerRaw(request("alice").copy(ageConfirmed = false))

		assertEquals(HttpStatusCode.BadRequest, response.status)
		assertEquals("", response.bodyAsText())
		assertNull(users.findUser("alice"))
		assertEquals(0, hasher.hashes.get())
	}

	@Test
	fun onlyTheCurrentTermsCanBeAcceptedAndOthersAreRefusedBeforeAnyWork() = testApplication {
		val users = InMemoryUserRepository()
		val hasher = CountingHasher()
		application { testModule(users = users, hasher = hasher) }
		val client = jsonClient()

		for (version in listOf(CURRENT_TERMS_VERSION - 1, CURRENT_TERMS_VERSION + 1)) {
			val response = client.registerRaw(request("alice").copy(termsVersion = version))
			assertEquals(HttpStatusCode.BadRequest, response.status, "version $version")
			assertEquals("", response.bodyAsText(), "version $version")
		}
		assertNull(users.findUser("alice"))
		assertEquals(0, hasher.hashes.get())
	}

	@Test
	fun ageRefusalIsIndistinguishableFromOtherValidationFailures() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val good = request("alice")

		val refusals = listOf(
			client.registerRaw(good.copy(ageConfirmed = false)),
			client.registerRaw(good.copy(username = "a@b")),
			client.registerRaw(good.copy(keyBundle = good.keyBundle.copy(identitySigningKey = "not valid!"))),
		)
		val shapes = refusals.map { response ->
			val headers = response.headers.entries().filter { it.key != "Date" }.associate { it.key to it.value }
			Triple(response.status, response.bodyAsText(), headers)
		}
		assertEquals(HttpStatusCode.BadRequest, shapes.first().first)
		assertEquals(1, shapes.toSet().size, "the refusals must be indistinguishable")
	}
}