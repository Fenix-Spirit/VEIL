import com.spiritfenix.veil.client.Login
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.client.SessionStore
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
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** A server whose refresh tokens say where they came from. */
private class FakeSessionServer {
	var usernameIsTaken = false

	private val engine = MockEngine { request ->
		when (request.url.encodedPath) {
			"/v1/auth/register" ->
				if (usernameIsTaken) respond("", HttpStatusCode.Conflict)
				else newSession("from-register", HttpStatusCode.Created)
			"/v1/auth/login" -> {
				val login = ProtocolJson.decodeFromString(
					LoginRequest.serializer(),
					request.body.toByteArray().decodeToString(),
				)
				if (login.password == "right") newSession("from-login", HttpStatusCode.OK)
				else respond("", HttpStatusCode.Unauthorized)
			}
			else -> respond("", HttpStatusCode.NotFound)
		}
	}

	private fun MockRequestHandleScope.newSession(refreshToken: String, status: HttpStatusCode): HttpResponseData =
		respond(
			ProtocolJson.encodeToString(
				AuthResponse.serializer(),
				AuthResponse("alice@server", "d1", "access", refreshToken, 1800),
			),
			status,
			headersOf(HttpHeaders.ContentType, "application/json"),
		)

	/** Starts the app. Calling it again with the same disk is a restart. */
	fun startApp(vault: KeyVault) = VeilClient("https://veil.test", engine, vault)
}

/** Step C17b, part 2: every new session is saved before the app uses it. */
class VeilClientSessionTest {
	private val server = FakeSessionServer()
	private val disk = FakeDisk()

	private suspend fun VeilClient.registerAlice() =
		register("alice", "right", termsVersion = 1, ageConfirmed = true)

	private suspend fun savedToken(): String? = SessionStore(disk.openVault()).load()

	@Test
	fun registeringSavesTheRefreshToken() = runTest {
		server.startApp(disk.openVault()).registerAlice()

		assertEquals("from-register", savedToken())
	}

	@Test
	fun loggingInReplacesTheRefreshToken() = runTest {
		server.startApp(disk.openVault()).registerAlice()

		server.startApp(disk.openVault()).login("alice", "right")

		assertEquals("from-login", savedToken())
	}

	@Test
	fun aWrongPasswordKeepsTheSavedToken() = runTest {
		server.startApp(disk.openVault()).registerAlice()

		assertEquals<Login>(Login.WrongCredentials, server.startApp(disk.openVault()).login("alice", "wrong"))

		assertEquals("from-register", savedToken())
	}

	@Test
	fun aDeviceWithoutTheKeysOfTheAccountSavesNoToken() = runTest {
		// Alice's account is from another device, so registering here only leaves new keys behind
		server.usernameIsTaken = true
		val client = server.startApp(disk.openVault())
		assertEquals<Registration>(Registration.UsernameTaken, client.registerAlice())
		assertNull(savedToken())

		// the password is right and the server answers with a session, but these are not her keys
		assertEquals<Login>(Login.NoKeysOnThisDevice, client.login("alice", "right"))

		assertNull(savedToken())
	}

	@Test
	fun aSessionThatCannotBeSavedIsNotUsed() = runTest {
		// two writes are allowed: the keys and the account. The third one, the token, fails.
		val client = server.startApp(CrashingVault(disk.openVault(), allowedPuts = 2))

		assertFailsWith<IllegalStateException> { client.registerAlice() }

		// not logged in, so connecting is refused before anything is sent
		assertFailsWith<IllegalStateException> { client.connect { } }
		assertNull(savedToken())

		// the account exists, so logging in repairs it
		val restarted = server.startApp(disk.openVault())
		assertEquals<Login>(Login.LoggedIn("alice@server"), restarted.login("alice", "right"))
		assertEquals("from-login", savedToken())
	}
}
