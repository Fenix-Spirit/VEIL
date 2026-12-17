package keys

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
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
import testModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class KeyFetchTest {
	private fun bundle(prekeys: Int) = KeyBundle(
		"sigkey", "agreekey", "agreesig",
		SignedPrekey(1, "signedprekey", "signedprekeysig"),
		(1..prekeys).map { OneTimePrekey(it, "opk$it") },
		1,
	)

	private fun ApplicationTestBuilder.jsonClient(): HttpClient =
		createClient { install(ContentNegotiation) { json(ProtocolJson) } }

	private suspend fun HttpClient.register(username: String, prekeys: Int = 2): AuthResponse =
		post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(RegisterRequest(username, "correct horse", bundle(prekeys), 1, true))
		}.body()

	private suspend fun HttpClient.fetchKeys(handle: String, token: String?): HttpResponse =
		get("/v1/keys/$handle") { if (token != null) bearerAuth(token) }

	@Test
	fun fetchingRequiresAToken() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice")
		assertEquals(HttpStatusCode.Unauthorized, client.fetchKeys("alice@server", null).status)
	}

	@Test
	fun aLoggedInUserGetsTheBundleWithExactlyOnePrekey() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice")
		val bob = client.register("bob")

		val response = client.fetchKeys("ALICE@server", bob.accessToken)
		assertEquals(HttpStatusCode.OK, response.status)
		val fetched = response.body<FetchedKeyBundle>()
		assertEquals("alice@server", fetched.handle)
		assertEquals(SignedPrekey(1, "signedprekey", "signedprekeysig"), fetched.signedPrekey)
		assertEquals(1, fetched.suite)
		assertEquals(OneTimePrekey(1, "opk1"), fetched.oneTimePrekey)
	}

	@Test
	fun everyFetchConsumesAPrekeyUntilTheyRunOut() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice", prekeys = 2)
		val bob = client.register("bob")

		val first = client.fetchKeys("alice@server", bob.accessToken).body<FetchedKeyBundle>()
		val second = client.fetchKeys("alice@server", bob.accessToken).body<FetchedKeyBundle>()
		val third = client.fetchKeys("alice@server", bob.accessToken).body<FetchedKeyBundle>()

		assertNotEquals(first.oneTimePrekey, second.oneTimePrekey)
		assertNull(third.oneTimePrekey)
		assertEquals("sigkey", third.identitySigningKey)
	}

	@Test
	fun fetchingOneUserDoesNotConsumeAnothersPrekeys() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice", prekeys = 1)
		client.register("carol", prekeys = 1)
		val bob = client.register("bob")

		client.fetchKeys("alice@server", bob.accessToken)
		assertEquals(OneTimePrekey(1, "opk1"), client.fetchKeys("carol@server", bob.accessToken).body<FetchedKeyBundle>().oneTimePrekey)
	}

	@Test
	fun everyUnresolvableHandleLooksTheSame() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice")
		val bob = client.register("bob")

		val misses = listOf("nobody@server", "alice@other", "alice", "a@b@server", "ab@server")
			.map { client.fetchKeys(it, bob.accessToken) }
		val shapes = misses.map { response ->
			val headers = response.headers.entries().filter { it.key != "Date" }.associate { it.key to it.value }
			Triple(response.status, response.bodyAsText(), headers)
		}
		assertEquals(HttpStatusCode.NotFound, shapes.first().first)
		assertEquals("", shapes.first().second)
		assertEquals(1, shapes.toSet().size, "no miss may tell the caller why it failed")
	}

	@Test
	fun anUnauthenticatedFetchConsumesNothing() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice", prekeys = 1)
		val bob = client.register("bob")

		client.fetchKeys("alice@server", null)
		client.fetchKeys("alice@server", "garbage")
		assertEquals(OneTimePrekey(1, "opk1"), client.fetchKeys("alice@server", bob.accessToken).body<FetchedKeyBundle>().oneTimePrekey)
	}
}