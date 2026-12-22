package auth

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import com.spiritfenix.veil.protocol.restdtos.auth.LoginRequest
import com.spiritfenix.veil.protocol.restdtos.auth.RefreshRequest
import com.spiritfenix.veil.server.auth.InMemorySessionRepository
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.PostgresSessionRepository
import com.spiritfenix.veil.server.auth.PostgresUserRepository
import com.spiritfenix.veil.server.keys.InMemoryKeyDirectory
import com.spiritfenix.veil.server.keys.PostgresKeyDirectory
import com.spiritfenix.veil.server.relay.InMemoryMessageQueue
import com.spiritfenix.veil.server.relay.PostgresMessageQueue
import com.spiritfenix.veil.server.storesFor
import freshDatabase
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import testHasher
import testModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * storesFor(store, env) builds all four stores at once from the STORE setting.
 * env looks up a setting by name; the real server uses System.getenv.
 */
class StoreSelectionTest {
	private fun postgresSettings(): Map<String, String> = freshDatabase().let {
		mapOf("POSTGRES_URL" to it.url, "POSTGRES_USER" to it.user, "POSTGRES_PASSWORD" to it.password)
	}

	@Test
	fun memorySelectsTheInMemoryStoresAndNeedsNoSettings() {
		storesFor("memory", emptyMap<String, String>()::get).use { stores ->
			assertIs<InMemoryUserRepository>(stores.users)
			assertIs<InMemorySessionRepository>(stores.sessions)
			assertIs<InMemoryKeyDirectory>(stores.keys)
			assertIs<InMemoryMessageQueue>(stores.queue)
		}
	}

	@Test
	fun postgresSelectsThePostgresStores() {
		storesFor("postgres", postgresSettings()::get).use { stores ->
			assertIs<PostgresUserRepository>(stores.users)
			assertIs<PostgresSessionRepository>(stores.sessions)
			assertIs<PostgresKeyDirectory>(stores.keys)
			assertIs<PostgresMessageQueue>(stores.queue)
		}
	}

	@Test
	fun closingThePostgresStoresClosesTheConnectionPool() {
		val stores = storesFor("postgres", postgresSettings()::get)
		stores.close()
		assertFails { runBlocking { stores.users.findUser("alice") } }
	}

	@Test
	fun aMissingOrUnknownStoreIsRejectedWithAMessageNamingTheSetting() {
		for (value in listOf(null, "", "Memory", "Postgres", "nonsense")) {
			val error = assertFailsWith<IllegalArgumentException> { storesFor(value, emptyMap<String, String>()::get) }
			assertTrue("STORE" in error.message.orEmpty(), "value: '$value'")
			assertTrue(value.orEmpty() in error.message.orEmpty(), "value: '$value'")
		}
	}

	@Test
	fun eachMissingDatabaseSettingIsNamedWithoutLeakingThePassword() {
		val all = mapOf(
			"POSTGRES_URL" to "jdbc:postgresql://localhost/veil",
			"POSTGRES_USER" to "veil",
			"POSTGRES_PASSWORD" to "s3cret-pw",
		)
		for (missing in all.keys) {
			val error = assertFailsWith<IllegalArgumentException> { storesFor("postgres", (all - missing)::get) }
			assertTrue(missing in error.message.orEmpty(), "missing: $missing")
			assertFalse("s3cret-pw" in error.message.orEmpty(), "missing: $missing")
		}
	}

	@Test
	fun aLoginSurvivesAServerRestart() {
		val settings = postgresSettings()
		lateinit var auth: AuthResponse

		storesFor("postgres", settings::get).use { stores ->
			runBlocking { assertNotNull(stores.users.createUser("alice", testHasher.hash("correct horse"))) }
			testApplication {
				application { testModule(stores.users, stores.sessions, stores.keys, queue = stores.queue) }
				auth = createClient { install(ContentNegotiation) { json(ProtocolJson) } }.post("/v1/auth/login") {
					contentType(ContentType.Application.Json)
					setBody(LoginRequest(username = "alice", password = "correct horse"))
				}.body()
			}
		}

		// new pool, new stores, new server: only the database is the same
		storesFor("postgres", settings::get).use { stores ->
			testApplication {
				application { testModule(stores.users, stores.sessions, stores.keys, queue = stores.queue) }
				val response = createClient { install(ContentNegotiation) { json(ProtocolJson) } }.post("/v1/auth/refresh") {
					contentType(ContentType.Application.Json)
					setBody(RefreshRequest(auth.refreshToken))
				}
				assertEquals(HttpStatusCode.OK, response.status)
				assertEquals(auth.handle, response.body<AuthResponse>().handle)
			}
		}
	}
}
