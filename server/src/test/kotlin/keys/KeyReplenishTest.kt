package keys

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.*
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import testModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyReplenishTest {
	private fun prekeys(range: IntRange) = range.map { OneTimePrekey(it, "opk$it") }

	private fun bundle(prekeyCount: Int) = KeyBundle(
		"sigkey", "agreekey", "agreesig",
		SignedPrekey(1, "signedprekey", "signedprekeysig"),
		prekeys(1..prekeyCount),
		1,
	)

	private fun ApplicationTestBuilder.jsonClient(): HttpClient =
		createClient { install(ContentNegotiation) { json(ProtocolJson) } }

	private suspend fun HttpClient.register(username: String, prekeyCount: Int): AuthResponse =
		post("/v1/auth/register") {
			contentType(ContentType.Application.Json)
			setBody(RegisterRequest(username, "correct horse", bundle(prekeyCount), 1, true))
		}.body()

	private suspend fun HttpClient.upload(token: String?, list: List<OneTimePrekey>): HttpResponse =
		put("/v1/keys/prekeys") {
			contentType(ContentType.Application.Json)
			if (token != null) bearerAuth(token)
			setBody(ReplenishPrekeysRequest(list))
		}

	private suspend fun HttpClient.drain(handle: String, token: String): List<OneTimePrekey> {
		val taken = mutableListOf<OneTimePrekey>()
		while (true) {
			val next = get("/v1/keys/$handle") { bearerAuth(token) }.body<FetchedKeyBundle>().oneTimePrekey ?: break
			taken += next
		}
		return taken
	}

	private suspend fun HttpClient.count(token: String?): HttpResponse =
		get("/v1/keys/prekeys") {
			if (token != null) bearerAuth(token)
		}

	@Test
	fun askingForTheCountRequiresAToken() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice", 1)
		assertEquals(HttpStatusCode.Unauthorized, client.count(null).status)
	}

	@Test
	fun theCountIsTheCallersOwnAndAskingHandsNothingOut() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 3)
		val bob = client.register("bob", 1)
		client.get("/v1/keys/alice@server") { bearerAuth(bob.accessToken) }

		val first = client.count(alice.accessToken)
		assertEquals(HttpStatusCode.OK, first.status)
		assertEquals(PrekeyCountResponse(2), first.body<PrekeyCountResponse>())
		assertEquals(PrekeyCountResponse(2), client.count(alice.accessToken).body<PrekeyCountResponse>())
		assertEquals(PrekeyCountResponse(1), client.count(bob.accessToken).body<PrekeyCountResponse>())
	}

	@Test
	fun uploadingRequiresAToken() = testApplication {
		application { testModule() }
		val client = jsonClient()
		client.register("alice", 1)
		assertEquals(HttpStatusCode.Unauthorized, client.upload(null, prekeys(10..11)).status)
	}

	@Test
	fun newPrekeysJoinThePoolAndAreHandedOut() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 1)
		val bob = client.register("bob", 1)

		val response = client.upload(alice.accessToken, prekeys(10..12))
		assertEquals(HttpStatusCode.OK, response.status)
		assertEquals(PrekeyCountResponse(4), response.body<PrekeyCountResponse>())

		assertEquals((prekeys(1..1) + prekeys(10..12)).toSet(), client.drain("alice@server", bob.accessToken).toSet())
	}

	@Test
	fun aUserCanOnlyAddToTheirOwnPool() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 1)
		val bob = client.register("bob", 1)

		client.upload(bob.accessToken, prekeys(20..22))

		assertEquals(prekeys(1..1), client.drain("alice@server", bob.accessToken))
		assertEquals(4, client.drain("bob@server", alice.accessToken).size)
	}

	@Test
	fun anIdAlreadyInThePoolIsAConflictAndAddsNothing() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 2)
		val bob = client.register("bob", 1)

		val response = client.upload(alice.accessToken, prekeys(2..3))
		assertEquals(HttpStatusCode.Conflict, response.status)
		assertEquals("", response.bodyAsText())
		assertEquals(prekeys(1..2).toSet(), client.drain("alice@server", bob.accessToken).toSet())
	}

	@Test
	fun aFullPoolRefusesMore() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 90)

		assertEquals(HttpStatusCode.Conflict, client.upload(alice.accessToken, prekeys(1000..1010)).status)
		assertEquals(HttpStatusCode.OK, client.upload(alice.accessToken, prekeys(1000..1009)).status)
	}

	@Test
	fun invalidUploadsAreBadRequestsWithNoBody() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 1)

		val invalid = listOf(
			emptyList(),
			listOf(OneTimePrekey(10, "not valid!")),
			listOf(OneTimePrekey(10, ""), OneTimePrekey(11, "ok")),
			listOf(OneTimePrekey(-1, "ok")),
			listOf(OneTimePrekey(10, "a"), OneTimePrekey(10, "b")),
			prekeys(1000..1100),
		)
		for (list in invalid) {
			val response = client.upload(alice.accessToken, list)
			assertEquals(HttpStatusCode.BadRequest, response.status, "upload: $list")
			assertEquals("", response.bodyAsText())
		}
	}

	@Test
	fun aRejectedUploadChangesNothing() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 2)
		val bob = client.register("bob", 1)

		client.upload(alice.accessToken, listOf(OneTimePrekey(10, "ok"), OneTimePrekey(10, "duplicate")))

		assertEquals(prekeys(1..2).toSet(), client.drain("alice@server", bob.accessToken).toSet())
		assertNull(client.get("/v1/keys/alice@server") { bearerAuth(bob.accessToken) }.body<FetchedKeyBundle>().oneTimePrekey)
	}

	@Test
	fun theCountReflectsPrekeysAlreadyHandedOut() = testApplication {
		application { testModule() }
		val client = jsonClient()
		val alice = client.register("alice", 3)
		val bob = client.register("bob", 1)

		client.get("/v1/keys/alice@server") { bearerAuth(bob.accessToken) }
		client.get("/v1/keys/alice@server") { bearerAuth(bob.accessToken) }

		val response = client.upload(alice.accessToken, prekeys(10..11))
		assertEquals(PrekeyCountResponse(3), response.body<PrekeyCountResponse>())
	}
}