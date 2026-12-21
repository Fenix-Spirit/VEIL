package auth

import MutableClock
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RefreshRequest
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import testHasher
import testModule
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Step 3b of refresh with rotation: POST /v1/auth/refresh.
 * Logout is used as the probe for "does this access token still work?".
 */
class RefreshRouteTest {
	private val start = Instant.parse("2026-12-21T10:00:00Z")

	private fun seededUsers() = InMemoryUserRepository().also { users ->
		runBlocking { users.createUser("alice", testHasher.hash("correct horse")) }
	}

	private fun ApplicationTestBuilder.jsonClient(): HttpClient =
		createClient { install(ContentNegotiation) { json(ProtocolJson) } }

	private suspend fun HttpClient.login(): AuthResponse =
		post("/v1/auth/login") {
			contentType(ContentType.Application.Json)
			setBody(LoginRequest(username = "alice", password = "correct horse"))
		}.body()

	private suspend fun HttpClient.refresh(refreshToken: String): HttpResponse =
		post("/v1/auth/refresh") {
			contentType(ContentType.Application.Json)
			setBody(RefreshRequest(refreshToken))
		}

	private suspend fun HttpClient.logout(accessToken: String): HttpResponse =
		post("/v1/auth/logout") { bearerAuth(accessToken) }

	@Test
	fun aValidRefreshTokenReturnsNewTokensForTheSameUserAndDevice() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val first = client.login()

		val response = client.refresh(first.refreshToken)
		assertEquals(HttpStatusCode.OK, response.status)
		val second = response.body<AuthResponse>()

		assertEquals(first.handle, second.handle)
		assertEquals(first.deviceId, second.deviceId)
		assertEquals(900L, second.expiresInSeconds)
		assertNotEquals(first.accessToken, second.accessToken)
		assertNotEquals(first.refreshToken, second.refreshToken)
		assertEquals(HttpStatusCode.NoContent, client.logout(second.accessToken).status)
	}

	@Test
	fun theOldAccessTokenDiesAtRotation() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val first = client.login()
		client.refresh(first.refreshToken)

		assertEquals(HttpStatusCode.Unauthorized, client.logout(first.accessToken).status)
	}

	@Test
	fun theNewRefreshTokenCanItselfBeRefreshed() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val first = client.login()
		val second = client.refresh(first.refreshToken).body<AuthResponse>()

		assertEquals(HttpStatusCode.OK, client.refresh(second.refreshToken).status)
	}

	@Test
	fun reusingAnOldRefreshTokenRevokesTheWholeFamily() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val first = client.login()
		val second = client.refresh(first.refreshToken).body<AuthResponse>()

		// someone presents the already-used token: a thief, or the real user after a thief
		assertEquals(HttpStatusCode.Unauthorized, client.refresh(first.refreshToken).status)

		// both halves of the family are now dead, including the session that looked fine
		assertEquals(HttpStatusCode.Unauthorized, client.logout(second.accessToken).status)
		assertEquals(HttpStatusCode.Unauthorized, client.refresh(second.refreshToken).status)
	}

	@Test
	fun reuseDoesNotTouchOtherLogins() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val phone = client.login()
		val laptop = client.login()                       // a different family
		client.refresh(phone.refreshToken)
		client.refresh(phone.refreshToken)                // reuse in the phone's family

		assertEquals(HttpStatusCode.NoContent, client.logout(laptop.accessToken).status)
	}

	@Test
	fun anAccessTokenIsNotARefreshToken() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val auth = client.login()

		assertEquals(HttpStatusCode.Unauthorized, client.refresh(auth.accessToken).status)
		assertEquals(HttpStatusCode.NoContent, client.logout(auth.accessToken).status)   // nothing was revoked
	}

	@Test
	fun aLoggedOutSessionCannotBeRefreshed() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val auth = client.login()
		client.logout(auth.accessToken)

		assertEquals(HttpStatusCode.Unauthorized, client.refresh(auth.refreshToken).status)
	}

	@Test
	fun theRefreshTokenWorksUntilItExpires() = testApplication {
		val clock = MutableClock(start)
		application { testModule(users = seededUsers(), clock = clock) }
		val client = jsonClient()

		val early = client.login()
		clock.advance(Duration.ofDays(29))
		assertEquals(HttpStatusCode.OK, client.refresh(early.refreshToken).status)

		val late = client.login()
		clock.advance(Duration.ofDays(31))
		assertEquals(HttpStatusCode.Unauthorized, client.refresh(late.refreshToken).status)
	}

	@Test
	fun refreshingKeepsALoginAlivePastThirtyDays() = testApplication {
		val clock = MutableClock(start)
		application { testModule(users = seededUsers(), clock = clock) }
		val client = jsonClient()

		val first = client.login()
		clock.advance(Duration.ofDays(20))
		val second = client.refresh(first.refreshToken).body<AuthResponse>()
		clock.advance(Duration.ofDays(20))               // day 40 since login, day 20 since refresh

		assertEquals(HttpStatusCode.OK, client.refresh(second.refreshToken).status)
	}

	@Test
	fun everyRejectionLooksTheSame() = testApplication {
		val clock = MutableClock(start)
		application { testModule(users = seededUsers(), clock = clock) }
		val client = jsonClient()

		val reused = client.login().also { client.refresh(it.refreshToken) }
		val loggedOut = client.login().also { client.logout(it.accessToken) }
		val expired = client.login()
		clock.advance(Duration.ofDays(31))

		val rejections = listOf(
			client.refresh("garbage"),
			client.refresh(reused.refreshToken),
			client.refresh(loggedOut.refreshToken),
			client.refresh(expired.refreshToken),
		)
		val shapes = rejections.map { response ->
			val headers = response.headers.entries().filter { it.key != "Date" }.associate { it.key to it.value }
			Triple(response.status, response.bodyAsText(), headers)
		}
		assertEquals(HttpStatusCode.Unauthorized, shapes.first().first)
		assertEquals("", shapes.first().second)
		assertEquals(1, shapes.toSet().size, "no rejection may tell the caller why it failed")
	}

	@Test
	fun ofParallelRefreshesWithOneTokenAtMostOneSucceeds() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val auth = client.login()

		val statuses = coroutineScope {
			(1..20).map { async { client.refresh(auth.refreshToken).status } }.awaitAll()
		}
		assertEquals(1, statuses.count { it == HttpStatusCode.OK })
		assertEquals(19, statuses.count { it == HttpStatusCode.Unauthorized })
	}
}
