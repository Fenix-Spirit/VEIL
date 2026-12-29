import com.spiritfenix.veil.client.net.InvalidServerAddress
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.storage.vault.KeyVault
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Remembers every registration that arrives, and then does what [answer] says. */
private class FakeRegisterServer(answer: suspend MockRequestHandleScope.() -> HttpResponseData) {
	val received = mutableListOf<RegisterRequest>()

	val engine = MockEngine { request ->
		val text = request.body.toByteArray().decodeToString()
		received += ProtocolJson.decodeFromString(RegisterRequest.serializer(), text)
		answer(this)
	}
}

/** What the server answers to a successful registration. Also used by VeilClientConnectTest. */
internal fun MockRequestHandleScope.accountCreated(): HttpResponseData = respond(
	ProtocolJson.encodeToString(
		AuthResponse.serializer(),
		AuthResponse("alice@server", "d1", "access", "refresh", 1800),
	),
	HttpStatusCode.Created,
	headersOf(HttpHeaders.ContentType, "application/json"),
)

/**
 * Step C14b, part 2b: registering through the public class.
 * What each HTTP answer means is already tested in ServerApiRegisterTest.
 */
class VeilClientRegisterTest {
	private fun clientFor(server: FakeRegisterServer, vault: KeyVault) =
		VeilClient("https://veil.test", server.engine, vault)

	private suspend fun VeilClient.registerAlice() =
		register("Alice", "correct horse", termsVersion = 3, ageConfirmed = true)

	@Test
	fun aNewAccountGivesTheHandleFromTheServer() = runTest {
		val server = FakeRegisterServer { accountCreated() }

		val result = clientFor(server, FakeDisk().openVault()).registerAlice()

		assertEquals<Registration>(Registration.Created("alice@server"), result)
	}

	@Test
	fun aTakenUsernameIsAResult() = runTest {
		val server = FakeRegisterServer { respond("", HttpStatusCode.Conflict) }

		val result = clientFor(server, FakeDisk().openVault()).registerAlice()

		assertEquals<Registration>(Registration.UsernameTaken, result)
	}

	@Test
	fun theServerReceivesWhatTheUserFilledIn() = runTest {
		val server = FakeRegisterServer { accountCreated() }

		clientFor(server, FakeDisk().openVault()).registerAlice()

		val request = server.received.single()
		assertEquals("Alice", request.username)
		assertEquals("correct horse", request.password)
		assertEquals(3, request.termsVersion)
		assertEquals(true, request.ageConfirmed)
	}

	@Test
	fun theKeysAreSavedBeforeTheServerReceivesThem() = runTest {
		val vault = FakeDisk().openVault()
		var savedAtThatMoment: KeyBundle? = null
		val server = FakeRegisterServer {
			savedAtThatMoment = KeyStore(vault).loadOwnKeys()?.toKeyBundle()
			accountCreated()
		}

		clientFor(server, vault).registerAlice()

		assertEquals(server.received.single().keyBundle, savedAtThatMoment)
	}

	@Test
	fun tryingAgainAfterALostAnswerSendsTheSameKeys() = runTest {
		val disk = FakeDisk()
		val server = FakeRegisterServer { throw Error("the connection dropped") }

		// the user even closes the app before trying again
		repeat(2) {
			assertFailsWith<RequestFailed> { clientFor(server, disk.openVault()).registerAlice() }
		}

		val (first, second) = server.received
		assertEquals(first.keyBundle, second.keyBundle)
	}

	@Test
	fun nothingIsSentWhenTheKeysCannotBeSaved() = runTest {
		val server = FakeRegisterServer { accountCreated() }
		val fullDisk = CrashingVault(FakeDisk().openVault(), allowedPuts = 0)

		assertFailsWith<IllegalStateException> { clientFor(server, fullDisk).registerAlice() }

		assertTrue(server.received.isEmpty())
	}

	@Test
	fun anUnencryptedServerIsRefusedImmediately() = runTest {
		val server = FakeRegisterServer { accountCreated() }
		val vault = FakeDisk().openVault()

		assertFailsWith<InvalidServerAddress> { VeilClient("http://veil.test", server.engine, vault) }
	}
}
