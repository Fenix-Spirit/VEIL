package db

import TestDatabase
import freshDatabase
import org.flywaydb.core.Flyway
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/**
 * These tests talk to a real PostgreSQL (Testcontainers, needs Docker) with plain JDBC,
 * so they check the SCHEMA itself, before any Kotlin repository exists.
 *
 * SQLState codes are PostgreSQL's standard error codes:
 * 23505 = unique_violation, 23502 = not_null_violation.
 */
class UsersMigrationTest {
	private fun migrate(db: TestDatabase) =
		Flyway.configure()
			.dataSource(db.url, db.user, db.password)
			.load()
			.migrate()

	private fun insertUser(db: TestDatabase, id: Uuid, username: String, passwordHash: String?) {
		db.connect().use { c ->
			c.prepareStatement("INSERT INTO users (id, username, password_hash) VALUES (?::uuid, ?, ?)").use { st ->
				st.setString(1, id.toString())
				st.setString(2, username)
				st.setString(3, passwordHash)
				st.executeUpdate()
			}
		}
	}

	private fun sqlStateOf(block: () -> Unit): String? = assertFailsWith<SQLException> { block() }.sqlState

	@Test
	fun migrationsApplyToAnEmptyDatabase() {
		val result = migrate(freshDatabase())
		assertTrue(result.success)
		assertTrue(result.migrationsExecuted >= 1)
	}

	@Test
	fun migratingTwiceDoesNothingTheSecondTime() {
		// this is what happens at every server start: already-applied migrations are skipped
		val db = freshDatabase()
		migrate(db)
		assertEquals(0, migrate(db).migrationsExecuted)
	}

	@Test
	fun aUserRowCanBeStoredAndReadBack() {
		val db = freshDatabase().also { migrate(it) }
		val id = Uuid.random()
		insertUser(db, id, "alice", "\$argon2id\$fake")

		db.connect().use { c ->
			c.prepareStatement("SELECT id, username, password_hash FROM users WHERE username = ?").use { st ->
				st.setString(1, "alice")
				st.executeQuery().use { rs ->
					assertTrue(rs.next())
					assertEquals(id.toString(), rs.getString("id"))
					assertEquals("\$argon2id\$fake", rs.getString("password_hash"))
				}
			}
		}
	}

	@Test
	fun theDatabaseRejectsADuplicateUsername() {
		// this replaces the mutex: even two servers racing can't create the same name twice
		val db = freshDatabase().also { migrate(it) }
		insertUser(db, Uuid.random(), "alice", "h1")
		assertEquals("23505", sqlStateOf { insertUser(db, Uuid.random(), "alice", "h2") })
	}

	@Test
	fun theDatabaseRejectsADuplicateId() {
		val db = freshDatabase().also { migrate(it) }
		val id = Uuid.random()
		insertUser(db, id, "alice", "h1")
		assertEquals("23505", sqlStateOf { insertUser(db, id, "bob", "h2") })
	}

	@Test
	fun aUserWithoutAPasswordHashIsRejected() {
		val db = freshDatabase().also { migrate(it) }
		assertEquals("23502", sqlStateOf { insertUser(db, Uuid.random(), "alice", null) })
	}
}
