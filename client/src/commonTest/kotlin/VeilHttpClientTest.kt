import com.spiritfenix.veil.client.net.veilHttpClient
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import io.ktor.client.call.body
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The HTTP client's settings. MockEngine plays the server, so nothing here uses the network. */
class VeilHttpClientTest {
	private val serverUrl = "http://veil.test:8080"
	private val json = headersOf(HttpHeaders.ContentType, "application/json")

	@Test
	fun aPathIsAddedToTheServerUrl() = runTest {
		val engine = MockEngine { respond("") }

		veilHttpClient(serverUrl, engine).get("/health")

		assertEquals("http://veil.test:8080/health", engine.requestHistory.single().url.toString())
	}

	@Test
	fun aBodyIsWrittenWithTheProtocolsJson() = runTest {
		val engine = MockEngine { respond("") }

		veilHttpClient(serverUrl, engine).post("/v1/auth/login") {
			contentType(ContentType.Application.Json)
			setBody(LoginRequest(username = "rodrigo", password = "secret"))
		}

		// ProtocolJson leaves nulls out, so there is no "deviceId":null
		assertEquals(
			"""{"username":"rodrigo","password":"secret"}""",
			engine.requestHistory.single().body.toByteArray().decodeToString(),
		)
	}

	@Test
	fun anAnswerWithAFieldWeDoNotKnowIsStillRead() = runTest {
		val answer = """{"handle":"rodrigo@server","deviceId":"d1","accessToken":"a","refreshToken":"r","expiresInSeconds":1800,"addedNextYear":true}"""
		val engine = MockEngine { respond(answer, HttpStatusCode.OK, json) }

		val response = veilHttpClient(serverUrl, engine).get("/anything").body<AuthResponse>()

		assertEquals(AuthResponse("rodrigo@server", "d1", "a", "r", 1800), response)
	}

	@Test
	fun aRefusalIsAnAnswerAndNotAnException() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Unauthorized) }

		val response = veilHttpClient(serverUrl, engine).get("/anything")

		assertEquals(HttpStatusCode.Unauthorized, response.status)
	}
}
