import com.spiritfenix.veil.client.RegisterResult
import com.spiritfenix.veil.client.RequestFailed
import com.spiritfenix.veil.client.ServerApi
import com.spiritfenix.veil.client.veilHttpClient
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/** What register() tells its caller for each thing the server, or the network, can do. */
class ServerApiRegisterTest {
	private val json = headersOf(HttpHeaders.ContentType, "application/json")
	private val session = AuthResponse("rodrigo@server", "d1", "access", "refresh", 1800)

	private fun apiWith(engine: MockEngine) = ServerApi(veilHttpClient("http://veil.test:8080", engine))

	private suspend fun newRequest() = RegisterRequest(
		username = "rodrigo",
		password = "correct horse",
		keyBundle = newOwnKeys().toKeyBundle(),
		termsVersion = 1,
		ageConfirmed = true,
	)

	@Test
	fun aCreatedAccountGivesTheSession() = runTest {
		val engine = MockEngine {
			respond(ProtocolJson.encodeToString(AuthResponse.serializer(), session), HttpStatusCode.Created, json)
		}

		val result = apiWith(engine).register(newRequest())

		assertEquals(session, assertIs<RegisterResult.Registered>(result).session)
	}

	@Test
	fun theRequestIsPostedToTheRegisterRoute() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Conflict) }
		val request = newRequest()

		apiWith(engine).register(request)

		val sent = engine.requestHistory.single()
		assertEquals(HttpMethod.Post, sent.method)
		assertEquals("/v1/auth/register", sent.url.encodedPath)
		assertEquals(
			ProtocolJson.encodeToString(RegisterRequest.serializer(), request),
			sent.body.toByteArray().decodeToString(),
		)
	}

	@Test
	fun aTakenUsernameIsAResultAndNotAnException() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Conflict) }

		assertIs<RegisterResult.UsernameTaken>(apiWith(engine).register(newRequest()))
	}

	@Test
	fun anyOtherStatusFailsAndSaysWhichStatusItWas() = runTest {
		for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.InternalServerError)) {
			val engine = MockEngine { respond("", status) }

			val error = assertFailsWith<RequestFailed> { apiWith(engine).register(newRequest()) }

			assertEquals(status.value, error.status)
		}
	}

	@Test
	fun noNetworkFailsWithoutAStatus() = runTest {
		// An Error and not an Exception, because the browser also throws things that are only Throwable
		val engine = MockEngine { throw Error("no network") }

		val error = assertFailsWith<RequestFailed> { apiWith(engine).register(newRequest()) }

		assertNull(error.status)
	}

	@Test
	fun anUnreadableAnswerDoesNotLeakTheTokens() = runTest {
		// The JSON is cut off in the middle, after the access token
		val engine = MockEngine {
			respond("""{"handle":"rodrigo@server","accessToken":"SECRET-TOKEN","refr""", HttpStatusCode.Created, json)
		}

		val error = assertFailsWith<RequestFailed> { apiWith(engine).register(newRequest()) }

		assertNull(error.cause)
		assertFalse("SECRET-TOKEN" in error.stackTraceToString())
	}

	@Test
	fun cancellingIsNotReportedAsAFailure() = runTest {
		val requestArrived = CompletableDeferred<Unit>()
		val engine = MockEngine {
			requestArrived.complete(Unit)
			awaitCancellation()
		}
		val request = newRequest()
		var thrown: Throwable? = null

		val job = launch {
			try {
				apiWith(engine).register(request)
			} catch (e: Throwable) {
				thrown = e
			}
		}
		requestArrived.await()
		job.cancelAndJoin()

		assertIs<CancellationException>(thrown)
	}
}
