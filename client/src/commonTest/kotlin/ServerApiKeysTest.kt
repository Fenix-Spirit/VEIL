import com.spiritfenix.veil.client.RequestFailed
import com.spiritfenix.veil.client.ServerApi
import com.spiritfenix.veil.client.veilHttpClient
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Fetching a contact's key bundle, before the first message to them. */
class ServerApiKeysTest {
	private val json = headersOf(HttpHeaders.ContentType, "application/json")

	private fun apiWith(engine: MockEngine) = ServerApi(veilHttpClient("http://veil.test:8080", engine))

	@Test
	fun aKnownContactGivesTheirBundle() = runTest {
		val bundle = newOwnKeys().asFetchedBundle("bob@server")
		val engine = MockEngine {
			respond(ProtocolJson.encodeToString(FetchedKeyBundle.serializer(), bundle), HttpStatusCode.OK, json)
		}

		assertEquals(bundle, apiWith(engine).fetchKeyBundle(accessToken = "access-1", handle = "bob@server"))
	}

	@Test
	fun theRequestCarriesTheHandleAndTheToken() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.NotFound) }

		apiWith(engine).fetchKeyBundle(accessToken = "access-1", handle = "bob@server")

		val sent = engine.requestHistory.single()
		assertEquals(HttpMethod.Get, sent.method)
		assertEquals("/v1/keys/bob@server", sent.url.encodedPath)
		assertEquals("Bearer access-1", sent.headers[HttpHeaders.Authorization])
	}

	@Test
	fun aHandleCanNotChangeTheRoute() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.NotFound) }

		apiWith(engine).fetchKeyBundle(accessToken = "access-1", handle = "a/b?c@server")

		// The / and the ? are part of the name here, so they must be escaped
		assertEquals("/v1/keys/a%2Fb%3Fc@server", engine.requestHistory.single().url.encodedPath)
	}

	@Test
	fun anUnknownContactGivesNull() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.NotFound) }

		assertNull(apiWith(engine).fetchKeyBundle(accessToken = "access-1", handle = "nobody@server"))
	}

	@Test
	fun anExpiredTokenFailsWithItsStatus() = runTest {
		val engine = MockEngine { respond("", HttpStatusCode.Unauthorized) }

		val error = assertFailsWith<RequestFailed> {
			apiWith(engine).fetchKeyBundle(accessToken = "expired", handle = "bob@server")
		}

		assertEquals(401, error.status)
	}

	@Test
	fun noNetworkIsNotTheSameAsAnUnknownContact() = runTest {
		val engine = MockEngine { throw Error("no network") }

		val error = assertFailsWith<RequestFailed> {
			apiWith(engine).fetchKeyBundle(accessToken = "access-1", handle = "bob@server")
		}

		assertNull(error.status)
	}
}
