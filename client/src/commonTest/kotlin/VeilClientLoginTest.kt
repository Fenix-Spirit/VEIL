import com.spiritfenix.veil.client.Account
import com.spiritfenix.veil.client.AccountStore
import com.spiritfenix.veil.client.KeyStore
import com.spiritfenix.veil.client.Login
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.client.RequestFailed
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.storage.vault.KeyVault
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val PASSWORD = "correct horse"

/** A server with one account, alice@server. Registering gives the device id "d1". */
private class FakeLoginServer {
	val paths = mutableListOf<String>()
	val logins = mutableListOf<LoginRequest>()

	val engine = MockEngine { request ->
		paths += request.url.encodedPath
		when (request.url.encodedPath) {
			"/v1/auth/register" -> accountCreated()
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
			else -> respond("this is not a WebSocket")
		}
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

	private suspend fun registerAndRestart(): VeilClient {
		server.startApp(disk.openVault()).register("alice", PASSWORD, termsVersion = 1, ageConfirmed = true)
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

		// MockEngine can't open a WebSocket, so trying to open one is as far as this test can see
		withContext(Dispatchers.Default) {
			assertFailsWith<RequestFailed> { client.connect { } }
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
}
