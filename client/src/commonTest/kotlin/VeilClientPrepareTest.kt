import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Step C14b, part 4a: from a text to an encrypted frame that is ready to be sent. */
class VeilClientPrepareTest {
	private val alice = "alice@server"
	private val bob = "bob@server"

	/** The handles that the client asked for. Each request costs that person a one-time prekey. */
	private val bundleRequests = mutableListOf<String>()

	/** A client whose server always answers with this key bundle. Null: that person doesn't exist. */
	private suspend fun clientWith(bundle: FetchedKeyBundle?): VeilClient {
		val engine = MockEngine { request ->
			if (request.url.encodedPath == "/v1/auth/register") {
				accountCreated()
			} else {
				bundleRequests += request.url.segments.last()
				if (bundle == null) {
					respond("", HttpStatusCode.NotFound)
				} else {
					respond(
						ProtocolJson.encodeToString(FetchedKeyBundle.serializer(), bundle),
						HttpStatusCode.OK,
						headersOf(HttpHeaders.ContentType, "application/json"),
					)
				}
			}
		}
		return VeilClient("https://veil.test", engine, FakeDisk().openVault())
	}

	private suspend fun VeilClient.registered(): VeilClient {
		register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		return this
	}

	@Test
	fun bobCanReadTheFirstMessage() = runTest {
		val bobKeys = newOwnKeys()
		val client = clientWith(bobKeys.asFetchedBundle()).registered()

		val message = assertNotNull(client.prepare(bob, "hi Bob", "id 1"))

		assertEquals("id 1", message.id, "the history already uses this id")
		assertEquals(bob, message.to)
		assertEquals(listOf(bob), bundleRequests)
		assertEquals("hi Bob", messengerWith(bobKeys).receive(alice, message.payload)?.decodeToString())
	}

	@Test
	fun theNextMessageDoesNotUseAnotherPrekey() = runTest {
		val bobKeys = newOwnKeys()
		val client = clientWith(bobKeys.asFetchedBundle()).registered()

		val first = assertNotNull(client.prepare(bob, "one", "id 1"))
		val second = assertNotNull(client.prepare(bob, "two", "id 2"))

		assertEquals(listOf(bob), bundleRequests, "the bundle may only be fetched once")
		val bobsMessenger = messengerWith(bobKeys)
		assertEquals("one", bobsMessenger.receive(alice, first.payload)?.decodeToString())
		assertEquals("two", bobsMessenger.receive(alice, second.payload)?.decodeToString())
	}

	@Test
	fun capitalLettersAreTheSameContact() = runTest {
		val client = clientWith(newOwnKeys().asFetchedBundle()).registered()

		val first = assertNotNull(client.prepare("Bob@Server", "one", "id 1"))
		assertNotNull(client.prepare(bob, "two", "id 2"))

		assertEquals(bob, first.to)
		assertEquals(listOf(bob), bundleRequests)
	}

	@Test
	fun anUnknownContactGivesNull() = runTest {
		val client = clientWith(bundle = null).registered()

		assertNull(client.prepare("nobody@server", "hello?", "id 1"))
	}

	@Test
	fun theKeysOfAnotherPersonAreRefused() = runTest {
		// the client asks for Bob, and the server answers with Carol
		val client = clientWith(newOwnKeys().asFetchedBundle(handle = "carol@server")).registered()

		assertFailsWith<RequestFailed> { client.prepare(bob, "only for Bob", "id 1") }
		assertFailsWith<RequestFailed> { client.prepare(bob, "only for Bob", "id 1") }

		assertEquals(listOf(bob, bob), bundleRequests, "no conversation may be saved, so it asks again")
	}

	@Test
	fun preparingNeedsAnAccount() = runTest {
		val client = clientWith(newOwnKeys().asFetchedBundle())

		assertFailsWith<IllegalStateException> { client.prepare(bob, "hi", "id 1") }

		assertEquals(emptyList(), bundleRequests)
	}
}
