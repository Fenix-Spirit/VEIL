import com.spiritfenix.veil.client.auth.Account
import com.spiritfenix.veil.client.auth.AccountStore
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.Login
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.auth.SessionStore
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSWORD = "correct horse"

/** A server with one account, alice@server. Registering gives the device id "d1". */
private class FakeLoginServer {
	val paths = mutableListOf<String>()
	val logins = mutableListOf<LoginRequest>()
	var keysRouteIsBroken = false

	/** Completed when the client asks for the WebSocket. */
	val socketTried = CompletableDeferred<Unit>()

	/** The keys of alice@server, from the first registration. */
	private var published: KeyBundle? = null

	val engine = MockEngine { request ->
		paths += request.url.encodedPath
		when (request.url.encodedPath) {
			"/v1/auth/register" -> {
				if (published == null) {
					published = ProtocolJson.decodeFromString(
						RegisterRequest.serializer(),
						request.body.toByteArray().decodeToString(),
					).keyBundle
					accountCreated()
				} else {
					respond("", HttpStatusCode.Conflict)
				}
			}
			"/v1/auth/login" -> {
				val login = ProtocolJson.decodeFromString(
					LoginRequest.serializer(),
					request.body.toByteArray().decodeToString(),
				)
				logins += login
				// like the real server: it invents a device id only when the client sends none
				if (login.password == PASSWORD) loggedIn(login.deviceId ?: "invented")
				else respond("", HttpStatusCode.Unauthorized)
			}
			else ->
				if (request.url.encodedPath.startsWith("/v1/keys/")) keyBundle()
				else {
					socketTried.complete(Unit)
					respond("this is not a WebSocket")
				}
		}
	}

	private fun MockRequestHandleScope.keyBundle(): HttpResponseData {
		if (keysRouteIsBroken) return respond("", HttpStatusCode.InternalServerError)
		val bundle = published ?: return respond("", HttpStatusCode.NotFound)
		val fetched = FetchedKeyBundle(
			handle = "alice@server",
			identitySigningKey = bundle.identitySigningKey,
			identityAgreementKey = bundle.identityAgreementKey,
			identityAgreementSignature = bundle.identityAgreementSignature,
			signedPrekey = bundle.signedPrekey,
			oneTimePrekey = bundle.oneTimePrekeys.firstOrNull(),
			suite = bundle.suite,
		)
		return respond(
			ProtocolJson.encodeToString(FetchedKeyBundle.serializer(), fetched),
			HttpStatusCode.OK,
			headersOf(HttpHeaders.ContentType, "application/json"),
		)
	}

	private fun MockRequestHandleScope.loggedIn(deviceId: String): HttpResponseData = respond(
		ProtocolJson.encodeToString(
			AuthResponse.serializer(),
			AuthResponse("alice@server", deviceId, "access", "refresh", 1800),
		),
		HttpStatusCode.OK,
		headersOf(HttpHeaders.ContentType, "application/json"),
	)

	/** Starts the app. Calling it again with the same disk is a restart. */
	fun startApp(vault: KeyVault) = VeilClient("https://veil.test", engine, vault)
}

/** Step C15c, part 1: getting back into the account after the app restarts. */
class VeilClientLoginTest {
	private val server = FakeLoginServer()
	private val disk = FakeDisk()

	/** Without the saved session, as after 30 days: otherwise no password would be needed. */
	private suspend fun registerAndRestart(): VeilClient {
		server.startApp(disk.openVault()).register("alice", PASSWORD, termsVersion = 1, ageConfirmed = true)
		SessionStore(disk.openVault()).delete()
		return server.startApp(disk.openVault())
	}

	@Test
	fun afterARestartTheRightPasswordLogsIn() = runTest {
		val client = registerAndRestart()

		assertEquals<Login>(Login.LoggedIn("alice@server"), client.login("alice", PASSWORD))
	}

	@Test
	fun afterLoggingInItCanConnect() = runTest {
		val client = registerAndRestart()
		client.login("alice", PASSWORD)

		// MockEngine can't open a WebSocket, so trying to open one is as far as this test can see.
		// connect keeps trying until it is cancelled, so the test stops it after the first try.
		withContext(Dispatchers.Default) {
			val connecting = launch { client.connect { } }
			withTimeout(5.seconds) { server.socketTried.await() }
			connecting.cancelAndJoin()
		}

		assertEquals("/ws", server.paths.last())
	}

	@Test
	fun theSavedDeviceIdIsSentAgain() = runTest {
		registerAndRestart().login("alice", PASSWORD)

		assertEquals("d1", server.logins.single().deviceId)
		assertEquals(Account("alice@server", "d1"), AccountStore(disk.openVault()).load())
	}

	@Test
	fun loggingInKeepsTheKeys() = runTest {
		val client = registerAndRestart()
		val before = assertNotNull(KeyStore(disk.openVault()).loadOwnKeys()).toKeyBundle()

		client.login("alice", PASSWORD)

		assertEquals(before, assertNotNull(KeyStore(disk.openVault()).loadOwnKeys()).toKeyBundle())
	}

	@Test
	fun aWrongPasswordIsAResultAndDoesNotLogIn() = runTest {
		val client = registerAndRestart()

		assertEquals<Login>(Login.WrongCredentials, client.login("alice", "wrong"))

		assertFailsWith<IllegalStateException> { client.connect { } }
	}

	@Test
	fun aDeviceWithoutKeysSendsNothingAndCreatesNoKeys() = runTest {
		val client = server.startApp(disk.openVault())

		assertEquals<Login>(Login.NoKeysOnThisDevice, client.login("alice", PASSWORD))

		assertEquals(emptyList(), server.paths, "the password must not leave a device that can't log in")
		assertNull(KeyStore(disk.openVault()).loadOwnKeys())
	}

	@Test
	fun aCrashBeforeSavingTheAccountIsRepairedByLoggingIn() = runTest {
		// one write is allowed: the keys. The account is never saved.
		val crashing = CrashingVault(disk.openVault(), allowedPuts = 1)
		assertFailsWith<IllegalStateException> {
			server.startApp(crashing).register("alice", PASSWORD, termsVersion = 1, ageConfirmed = true)
		}

		val result = server.startApp(disk.openVault()).login("alice", PASSWORD)

		assertEquals<Login>(Login.LoggedIn("alice@server"), result)
		assertNull(server.logins.single().deviceId, "this device doesn't know its id")
		assertEquals(Account("alice@server", "invented"), AccountStore(disk.openVault()).load())
	}

	// ---- part 2a: one vault holds one account

	@Test
	fun anotherAccountIsRefusedAndNothingIsSent() = runTest {
		val client = registerAndRestart()
		server.paths.clear()

		assertEquals<Login>(Login.OtherAccountOnThisDevice, client.login("bob", PASSWORD))

		assertEquals(emptyList(), server.paths, "Bob's password and Alice's device id must not be sent together")
		assertEquals(Account("alice@server", "d1"), AccountStore(disk.openVault()).load())
		assertFailsWith<IllegalStateException> { client.connect { } }
	}

	@Test
	fun aSimilarUsernameIsAlsoAnotherAccount() = runTest {
		val client = registerAndRestart()

		for (username in listOf("alic", "alice2", "malice")) {
			assertEquals<Login>(Login.OtherAccountOnThisDevice, client.login(username, PASSWORD), username)
		}
	}

	@Test
	fun capitalLettersAreTheSameAccount() = runTest {
		val client = registerAndRestart()

		assertEquals<Login>(Login.LoggedIn("alice@server"), client.login("Alice", PASSWORD))
	}

	@Test
	fun registeringASecondAccountIsRefusedAndNothingIsSent() = runTest {
		val client = registerAndRestart()
		server.paths.clear()

		val result = client.register("bob", PASSWORD, termsVersion = 1, ageConfirmed = true)

		assertEquals<Registration>(Registration.AccountAlreadyOnThisDevice, result)
		assertEquals(emptyList(), server.paths, "Bob's account would get Alice's keys")
		assertEquals(Account("alice@server", "d1"), AccountStore(disk.openVault()).load())
	}

	// ---- part 2b: keys are saved, but no account

	@Test
	fun keysFromAFailedRegistrationAreNotTheKeysOfTheAccount() = runTest {
		// Alice has an account, made on her old laptop
		server.startApp(FakeDisk().openVault()).register("alice", PASSWORD, termsVersion = 1, ageConfirmed = true)
		// on the new laptop she tries to register first, which creates new keys here ...
		val client = server.startApp(disk.openVault())
		assertEquals<Registration>(
			Registration.UsernameTaken,
			client.register("alice", PASSWORD, termsVersion = 1, ageConfirmed = true),
		)

		// ... and then she logs in, with the right password
		assertEquals<Login>(Login.NoKeysOnThisDevice, client.login("alice", PASSWORD))

		assertNull(AccountStore(disk.openVault()).load())
		assertFailsWith<IllegalStateException> { client.connect { } }
	}

	@Test
	fun aNormalLoginDoesNotSpendAPrekey() = runTest {
		registerAndRestart().login("alice", PASSWORD)

		assertTrue(server.paths.none { it.startsWith("/v1/keys/") }, "the saved account already proves whose keys these are")
	}

	@Test
	fun ifTheKeysCannotBeCheckedNothingIsSaved() = runTest {
		val crashing = CrashingVault(disk.openVault(), allowedPuts = 1)
		assertFailsWith<IllegalStateException> {
			server.startApp(crashing).register("alice", PASSWORD, termsVersion = 1, ageConfirmed = true)
		}
		val client = server.startApp(disk.openVault())

		server.keysRouteIsBroken = true
		assertFailsWith<RequestFailed> { client.login("alice", PASSWORD) }
		assertNull(AccountStore(disk.openVault()).load())
		assertFailsWith<IllegalStateException> { client.connect { } }

		// trying again later works
		server.keysRouteIsBroken = false
		assertEquals<Login>(Login.LoggedIn("alice@server"), client.login("alice", PASSWORD))
	}
}
