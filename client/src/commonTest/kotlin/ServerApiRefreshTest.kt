import com.spiritfenix.veil.client.net.RefreshResult
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.net.ServerApi
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RefreshRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Step C17a: what refresh() tells its caller for each answer of the server.
 * "Refused" means that only the password helps now. RequestFailed means that we don't know,
 * so the two must never be mixed up: that would log the user out because of a bad connection.
 */
class ServerApiRefreshTest {
	private val json = headersOf(HttpHeaders.ContentType, "application/json")
	private val newSession = AuthResponse("alice@server", "d1", "new access", "new refresh", 1800)

	private fun apiWith(engine: MockEngine) = ServerApi("http://veil.test:8080", engine)

	@Test
	fun aGoodRefreshTokenGivesTheNewSession() = runTest {
		val engine = MockEngine {
			respond(ProtocolJson.encodeToString(AuthResponse.serializer(), newSession), HttpStatusCode.OK, json)
		}

		val result = apiWith(engine).refresh("old refresh")

		assertEquals(newSession, assertIs<RefreshResult.Refreshed>(result).session)
	}

	@Test
	fun theTokenTravelsOnlyInTheBody() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Unauthorized) }

		apiWith(engine).refresh("old refresh")

		val sent = engine.requestHistory.single()
		assertEquals(HttpMethod.Post, sent.method)
		assertEquals("/v1/auth/refresh", sent.url.encodedPath)
		assertEquals(
			ProtocolJson.encodeToString(RefreshRequest.serializer(), RefreshRequest("old refresh")),
			sent.body.toByteArray().decodeToString(),
		)
		assertNull(sent.headers[HttpHeaders.Authorization])
	}

	@Test
	fun aRefusedTokenIsAResultAndNotAnException() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Unauthorized) }

		assertIs<RefreshResult.Refused>(apiWith(engine).refresh("old refresh"))
	}

	@Test
	fun aServerProblemIsNotARefusal() = runTest {
		for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.InternalServerError)) {
			val engine = MockEngine { respond("", status) }

			val error = assertFailsWith<RequestFailed> { apiWith(engine).refresh("old refresh") }

			assertEquals(status.value, error.status)
		}
	}

	@Test
	fun noConnectionIsNotARefusal() = runTest {
		val engine = MockEngine { throw IllegalStateException("no network") }

		val error = assertFailsWith<RequestFailed> { apiWith(engine).refresh("old refresh") }

		assertNull(error.status)
	}

	@Test
	fun anUnreadableAnswerDoesNotLeakTheTokens() = runTest {
		// The JSON is cut off in the middle, after the access token
		val engine = MockEngine {
			respond("""{"handle":"alice@server","accessToken":"SECRET-TOKEN","refr""", HttpStatusCode.OK, json)
		}

		val error = assertFailsWith<RequestFailed> { apiWith(engine).refresh("old refresh") }

		assertNull(error.status)
		assertNull(error.cause)
		assertFalse("SECRET-TOKEN" in error.stackTraceToString())
	}
}
