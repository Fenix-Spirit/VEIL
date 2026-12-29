import com.spiritfenix.veil.client.Login
import com.spiritfenix.veil.client.Registration
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.client.auth.SessionStore
import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import com.spiritfenix.veil.storage.vault.KeyVault
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Real time, because a refresh has a time limit (runTest would skip straight to the end of it). */
private fun realTimeTest(test: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, test) }

/** A server whose refresh tokens say where they came from. */
private class FakeSessionServer {
	val paths = mutableListOf<String>()
	var usernameIsTaken = false
	var refusesRefreshes = false
	var bobsBundle: FetchedKeyBundle? = null

	/** The only access token that works now. Every new session gets another one. */
	private var validAccessToken = "none yet"
	private var sessions = 0

	/** What happens after 30 minutes. */
	fun expireAccessToken() { validAccessToken = "expired" }

	private val engine = MockEngine { request ->
		val path = request.url.encodedPath
		paths += path
		when {
			path == "/v1/auth/register" ->
				if (usernameIsTaken) respond("", HttpStatusCode.Conflict)
				else newSession("from-register", HttpStatusCode.Created)
			path == "/v1/auth/login" -> {
				val login = ProtocolJson.decodeFromString(
					LoginRequest.serializer(),
					request.body.toByteArray().decodeToString(),
				)
				if (login.password == "right") newSession("from-login", HttpStatusCode.OK)
				else respond("", HttpStatusCode.Unauthorized)
			}
			path == "/v1/auth/refresh" ->
				if (refusesRefreshes) respond("", HttpStatusCode.Unauthorized)
				else newSession("from-refresh", HttpStatusCode.OK)
			request.headers[HttpHeaders.Authorization] != "Bearer $validAccessToken" ->
				respond("", HttpStatusCode.Unauthorized)
			else -> {
				val bundle = bobsBundle
				if (bundle == null) respond("", HttpStatusCode.NotFound)
				else respond(
					ProtocolJson.encodeToString(FetchedKeyBundle.serializer(), bundle),
					HttpStatusCode.OK,
					headersOf(HttpHeaders.ContentType, "application/json"),
				)
			}
		}
	}

	private fun MockRequestHandleScope.newSession(refreshToken: String, status: HttpStatusCode): HttpResponseData {
		sessions++
		validAccessToken = "access-$sessions"
		return respond(
			ProtocolJson.encodeToString(
				AuthResponse.serializer(),
				AuthResponse("alice@server", "d1", validAccessToken, refreshToken, 1800),
			),
			status,
			headersOf(HttpHeaders.ContentType, "application/json"),
		)
	}

	/** Starts the app. Calling it again with the same disk is a restart. */
	fun startApp(vault: KeyVault) = VeilClient("https://veil.test", engine, vault)
}

/** Step C17b, parts 2 and 5b: every new session is saved, and requests renew it when they have to. */
class VeilClientSessionTest {
	private val server = FakeSessionServer()
	private val disk = FakeDisk()
	private val bob = "bob@server"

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

	// ---- part 5b: requests use withToken

	@Test
	fun anExpiredAccessTokenIsRenewedWithoutAnError() = realTimeTest {
		server.bobsBundle = newOwnKeys().asFetchedBundle()
		val client = server.startApp(disk.openVault())
		client.registerAlice()
		server.paths.clear()

		server.expireAccessToken()
		assertNotNull(client.prepare(bob, "hi Bob", "id 1"))

		assertEquals(listOf("/v1/keys/$bob", "/v1/auth/refresh", "/v1/keys/$bob"), server.paths)
		assertEquals("from-refresh", savedToken())
	}

	@Test
	fun afterARestartNoPasswordIsNeeded() = realTimeTest {
		server.bobsBundle = newOwnKeys().asFetchedBundle()
		server.startApp(disk.openVault()).registerAlice()
		server.paths.clear()

		assertNotNull(server.startApp(disk.openVault()).prepare(bob, "hi Bob", "id 1"))

		// it knows that it has no access token, so it asks for one first
		assertEquals(listOf("/v1/auth/refresh", "/v1/keys/$bob"), server.paths)
	}

	@Test
	fun afterARefusedRefreshTheAppIsLoggedOut() = realTimeTest {
		val client = server.startApp(disk.openVault())
		client.registerAlice()
		server.expireAccessToken()
		server.refusesRefreshes = true

		assertEquals(401, assertFailsWith<RequestFailed> { client.prepare(bob, "hi Bob", "id 1") }.status)

		assertNull(savedToken())
		val error = assertFailsWith<IllegalStateException> { client.connect { } }
		assertEquals(true, "log in" in error.message.orEmpty(), "the error was: ${error.message}")
	}

	// ---- part 6: the app watches who is logged in

	/** Fails after 5 seconds instead of waiting forever for a value that never comes. */
	private suspend fun Channel<String?>.next(): String? = withTimeout(5.seconds) { receive() }

	@Test
	fun aNewDeviceHasNobodyLoggedIn() = runTest {
		assertNull(server.startApp(disk.openVault()).watchLogin().first())
	}

	@Test
	fun afterARestartTheFirstValueIsTheHandle() = runTest {
		server.startApp(disk.openVault()).registerAlice()
		server.paths.clear()

		// not null first: the app would show the login screen for a moment
		assertEquals("alice@server", server.startApp(disk.openVault()).watchLogin().first())
		assertEquals(emptyList(), server.paths, "the chats must open without internet too")
	}

	@Test
	fun theScreenFollowsLoginAndRefusal() = realTimeTest {
		val client = server.startApp(disk.openVault())
		val screen = Channel<String?>(Channel.UNLIMITED)
		val watching = launch { client.watchLogin().collect { screen.send(it) } }
		assertNull(screen.next())

		client.registerAlice()
		assertEquals("alice@server", screen.next())

		server.expireAccessToken()
		server.refusesRefreshes = true
		assertFailsWith<RequestFailed> { client.prepare(bob, "hi Bob", "id 1") }
		assertNull(screen.next(), "back to the login screen")

		client.login("alice", "right")
		assertEquals("alice@server", screen.next())
		watching.cancel()
	}

	@Test
	fun aRenewedSessionChangesNothingOnTheScreen() = realTimeTest {
		server.bobsBundle = newOwnKeys().asFetchedBundle()
		val client = server.startApp(disk.openVault())
		client.registerAlice()
		val screen = Channel<String?>(Channel.UNLIMITED)
		val watching = launch { client.watchLogin().collect { screen.send(it) } }
		assertEquals("alice@server", screen.next())

		server.expireAccessToken()
		assertNotNull(client.prepare(bob, "hi Bob", "id 1"))
		delay(100.milliseconds)

		assertTrue(screen.tryReceive().isFailure, "the user must not notice a refresh")
		watching.cancel()
	}
}
