package db

import TestDatabase
import com.spiritfenix.veil.server.auth.PostgresUserRepository
import com.spiritfenix.veil.server.db.DatabaseConfig
import com.spiritfenix.veil.server.db.PostgresDatabase
import freshDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Step P3 of PostgreSQL: opening the database the way the real server will.
 * PostgresDatabase(config) opens a connection pool, applies the migrations, and gives
 * the repositories an Exposed Database. close() shuts the pool down.
 */
class PostgresDatabaseTest {
	private fun TestDatabase.config() = DatabaseConfig(url = url, user = user, password = password)

	@Test
	fun openingAnEmptyDatabaseCreatesTheTables() = runBlocking<Unit> {
		PostgresDatabase(freshDatabase().config()).use { db ->
			assertNotNull(PostgresUserRepository(db.database).createUser("alice", "HASH-A"))
		}
	}

	@Test
	fun openingAgainKeepsTheData() = runBlocking<Unit> {
		val config = freshDatabase().config()
		val alice = PostgresDatabase(config).use { PostgresUserRepository(it.database).createUser("alice", "HASH-A") }
		assertNotNull(alice)

		PostgresDatabase(config).use { db ->
			assertEquals(alice, PostgresUserRepository(db.database).findUser("alice"))
		}
	}

	@Test
	fun connectionsAreReusedInsteadOfReopened() {
		PostgresDatabase(freshDatabase().config()).use { db ->
			// PostgreSQL runs one process per connection, so its process id identifies the connection
			val connections = (1..30).map {
				transaction(db.database) {
					exec("SELECT pg_backend_pid()") { rs -> rs.next(); rs.getInt(1) }
				}
			}.toSet()
			assertTrue(connections.size <= 10, "30 transactions used ${connections.size} connections")
		}
	}

	@Test
	fun moreRequestsThanConnectionsWaitTheirTurn() = runBlocking<Unit> {
		PostgresDatabase(freshDatabase().config()).use { db ->
			val users = PostgresUserRepository(db.database)
			val created = (1..50).map { i ->
				async(Dispatchers.Default) { users.createUser("user$i", "HASH-$i") }
			}.awaitAll()
			assertEquals(50, created.filterNotNull().size)
		}
	}

	@Test
	fun aClosedDatabaseCannotBeUsed() {
		val db = PostgresDatabase(freshDatabase().config())
		db.close()
		assertFails { transaction(db.database) { exec("SELECT 1") } }
	}

	@Test
	fun aWrongPasswordFailsWhenOpening() {
		// the server must refuse to start, not discover the problem on the first request
		val config = freshDatabase().let { DatabaseConfig(url = it.url, user = it.user, password = "wrong") }
		assertFails { PostgresDatabase(config) }
	}

	@Test
	fun theConfigNeverPrintsThePassword() {
		val config = DatabaseConfig(url = "jdbc:postgresql://localhost/veil", user = "veil", password = "s3cret-pw")
		assertFalse("s3cret-pw" in config.toString())
	}
}
