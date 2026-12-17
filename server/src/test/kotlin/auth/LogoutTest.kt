package auth

import MutableClock
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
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
import kotlinx.coroutines.runBlocking
import testHasher
import testModule
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class LogoutTest {
	private val start = Instant.parse("2026-12-14T10:00:00Z")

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

	private suspend fun HttpClient.logout(token: String?): HttpResponse =
		post("/v1/auth/logout") { if (token != null) bearerAuth(token) }

	@Test
	fun noTokenIsUnauthorized() = testApplication {
		application { testModule(users = seededUsers()) }
		val response = jsonClient().logout(null)
		assertEquals(HttpStatusCode.Unauthorized, response.status)
		assertEquals("", response.bodyAsText())
	}

	@Test
	fun aGarbageTokenIsUnauthorized() = testApplication {
		application { testModule(users = seededUsers()) }
		assertEquals(HttpStatusCode.Unauthorized, jsonClient().logout("garbage").status)
	}

	@Test
	fun aValidTokenLogsOutAndThenStopsWorking() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val auth = client.login()

		assertEquals(HttpStatusCode.NoContent, client.logout(auth.accessToken).status)
		assertEquals(HttpStatusCode.Unauthorized, client.logout(auth.accessToken).status)
	}

	@Test
	fun loggingOutOneSessionLeavesTheOtherWorking() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val first = client.login()
		val second = client.login()

		assertEquals(HttpStatusCode.NoContent, client.logout(first.accessToken).status)
		assertEquals(HttpStatusCode.NoContent, client.logout(second.accessToken).status)
	}

	@Test
	fun theRefreshTokenIsNotAnAccessToken() = testApplication {
		application { testModule(users = seededUsers()) }
		val client = jsonClient()
		val auth = client.login()
		assertEquals(HttpStatusCode.Unauthorized, client.logout(auth.refreshToken).status)
		assertEquals(HttpStatusCode.NoContent, client.logout(auth.accessToken).status)
	}

	@Test
	fun theAccessTokenWorksUntilItExpires() = testApplication {
		val clock = MutableClock(start)
		application { testModule(users = seededUsers(), clock = clock) }
		val client = jsonClient()

		val early = client.login()
		clock.advance(Duration.ofMinutes(14))
		assertEquals(HttpStatusCode.NoContent, client.logout(early.accessToken).status)

		val late = client.login()
		clock.advance(Duration.ofMinutes(16))
		assertEquals(HttpStatusCode.Unauthorized, client.logout(late.accessToken).status)
	}

	@Test
	fun everyRejectionLooksTheSame() = testApplication {
		val clock = MutableClock(start)
		application { testModule(users = seededUsers(), clock = clock) }
		val client = jsonClient()

		val revoked = client.login().also { client.logout(it.accessToken) }
		val expired = client.login()
		clock.advance(Duration.ofMinutes(16))

		val rejections = listOf(
			client.logout(null),
			client.logout("garbage"),
			client.logout(revoked.accessToken),
			client.logout(expired.accessToken),
		)
		val shapes = rejections.map { response ->
			val headers = response.headers.entries().filter { it.key != "Date" }.associate { it.key to it.value }
			Triple(response.status, response.bodyAsText(), headers)
		}
		assertEquals(HttpStatusCode.Unauthorized, shapes.first().first)
		assertEquals(1, shapes.toSet().size, "no rejection may tell the caller why it failed")
	}
}