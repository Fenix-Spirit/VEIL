import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.protocol.CURRENT_TERMS_VERSION
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** Knows register, login and logout. [logout] says what it does when asked to log out. */
private class FakeLogoutServer(
	private val logout: suspend MockRequestHandleScope.() -> HttpResponseData = { respond("", HttpStatusCode.NoContent) },
) {
	var loggedOutWith: String? = null

	val engine = MockEngine { request ->
		when (request.url.encodedPath) {
			"/v1/auth/register" -> accountCreated()
			"/v1/auth/login" -> respond(
				ProtocolJson.encodeToString(
					AuthResponse.serializer(),
					AuthResponse("alice@server", "d1", "access", "refresh", 1800),
				),
				HttpStatusCode.OK,
				headersOf(HttpHeaders.ContentType, "application/json"),
			)
			"/v1/auth/logout" -> {
				loggedOutWith = request.headers[HttpHeaders.Authorization]
				logout()
			}
			else -> respond("", HttpStatusCode.NotFound)
		}
	}
}

class VeilClientLogoutTest {
	private val disk = FakeDisk()

	private suspend fun alice(server: FakeLogoutServer): VeilClient {
		val client = VeilClient("https://veil.test", server.engine, disk.openVault())
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		return client
	}

	@Test
	fun logoutTellsTheServerAndForgetsTheSession() = runTest {
		val server = FakeLogoutServer()
		val client = alice(server)

		client.logout()

		assertEquals("Bearer access", server.loggedOutWith)
		assertNull(client.watchLogin().first())
	}

	@Test
	fun logoutWorksWhenTheServerCannotBeReached() = runTest {
		val client = alice(FakeLogoutServer { throw Error("no network") })

		client.logout()

		assertNull(client.watchLogin().first())
	}

	// after a restart there is no access token, so even getting one needs the server
	@Test
	fun logoutWorksOfflineAfterARestart() = runTest {
		alice(FakeLogoutServer())
		val restarted = VeilClient("https://veil.test", MockEngine { throw Error("no network") }, disk.openVault())

		restarted.logout()

		assertNull(restarted.watchLogin().first())
	}

	// question 18: A
	@Test
	fun theAccountAndItsMessagesStayOnTheDevice() = runTest {
		val client = alice(FakeLogoutServer())
		HistoryStore(disk.openVault()).append("bob@server", StoredMessage("1", false, 1_000, "hi"))

		client.logout()

		assertTrue(client.hasAccount())
		assertEquals(1, client.chats().size)
	}

	@Test
	fun theSameAccountCanLogInAgain() = runTest {
		val client = alice(FakeLogoutServer())
		client.logout()

		client.login("alice", "correct horse")

		assertEquals("alice@server", client.watchLogin().first())
	}
}
