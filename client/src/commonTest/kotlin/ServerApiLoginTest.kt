import com.spiritfenix.veil.client.net.LoginResult
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.net.ServerApi
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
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
 * Step C15a: what login() tells its caller for each answer of the server.
 * No network and cancelling are already tested in ServerApiRegisterTest, through the same helper.
 */
class ServerApiLoginTest {
	private val json = headersOf(HttpHeaders.ContentType, "application/json")
	private val session = AuthResponse("alice@server", "d1", "access", "refresh", 1800)
	private val request = LoginRequest("alice", "correct horse", deviceId = "d1")

	private fun apiWith(engine: MockEngine) = ServerApi("http://veil.test:8080", engine)

	@Test
	fun theRightPasswordGivesTheSession() = runTest {
		val engine = MockEngine {
			respond(ProtocolJson.encodeToString(AuthResponse.serializer(), session), HttpStatusCode.OK, json)
		}

		val result = apiWith(engine).login(request)

		assertEquals(session, assertIs<LoginResult.LoggedIn>(result).session)
	}

	@Test
	fun theRequestIsPostedToTheLoginRoute() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Unauthorized) }

		apiWith(engine).login(request)

		val sent = engine.requestHistory.single()
		assertEquals(HttpMethod.Post, sent.method)
		assertEquals("/v1/auth/login", sent.url.encodedPath)
		assertEquals(
			ProtocolJson.encodeToString(LoginRequest.serializer(), request),
			sent.body.toByteArray().decodeToString(),
		)
	}

	@Test
	fun wrongCredentialsAreAResultAndNotAnException() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Unauthorized) }

		assertIs<LoginResult.WrongCredentials>(apiWith(engine).login(request))
	}

	@Test
	fun anyOtherStatusFailsAndSaysWhichStatusItWas() = runTest {
		for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.InternalServerError)) {
			val engine = MockEngine { respond("", status) }

			val error = assertFailsWith<RequestFailed> { apiWith(engine).login(request) }

			assertEquals(status.value, error.status)
		}
	}

	@Test
	fun anUnreadableAnswerDoesNotLeakTheTokens() = runTest {
		// The JSON is cut off in the middle, after the access token
		val engine = MockEngine {
			respond("""{"handle":"alice@server","accessToken":"SECRET-TOKEN","refr""", HttpStatusCode.OK, json)
		}

		val error = assertFailsWith<RequestFailed> { apiWith(engine).login(request) }

		// no status: the server said OK, and the problem was reading its answer
		assertNull(error.status)
		assertNull(error.cause)
		assertFalse("SECRET-TOKEN" in error.stackTraceToString())
	}
}
