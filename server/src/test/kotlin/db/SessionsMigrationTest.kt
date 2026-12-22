package db

import TestDatabase
import migratedDatabase
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/**
 * Step P4a of PostgreSQL: the sessions table (migration V2), checked with plain JDBC.
 * SQLState 23503 = foreign_key_violation, 23505 = unique_violation.
 */
class SessionsMigrationTest {
	private fun TestDatabase.insertUser(username: String): Uuid {
		val id = Uuid.random()
		connect().use { c ->
			c.prepareStatement("INSERT INTO users (id, username, password_hash) VALUES (?::uuid, ?, 'HASH')").use { st ->
				st.setString(1, id.toString())
				st.setString(2, username)
				st.executeUpdate()
			}
		}
		return id
	}

	/** Leaves revoked_at and rotated_at out: a new session has neither. */
	private fun TestDatabase.insertSession(userId: Uuid, accessHash: String, refreshHash: String) {
		val id = Uuid.random().toString()
		connect().use { c ->
			c.prepareStatement(
				"""
				INSERT INTO sessions (id, user_id, device_id, access_token_hash, refresh_token_hash,
					access_expires_at, refresh_expires_at, created_at, family_id)
				VALUES (?::uuid, ?::uuid, ?::uuid, ?, ?,
					'2026-12-22T10:30:00Z', '2027-01-21T10:00:00Z', '2026-12-22T10:00:00Z', ?::uuid)
				""".trimIndent()
			).use { st ->
				st.setString(1, id)
				st.setString(2, userId.toString())
				st.setString(3, Uuid.random().toString())
				st.setString(4, accessHash)
				st.setString(5, refreshHash)
				st.setString(6, id)
				st.executeUpdate()
			}
		}
	}

	private fun TestDatabase.count(sql: String): Int = connect().use { c ->
		c.createStatement().use { st ->
			st.executeQuery(sql).use { rs -> rs.next(); rs.getInt(1) }
		}
	}

	private fun sqlStateOf(block: () -> Unit): String? = assertFailsWith<SQLException> { block() }.sqlState

	@Test
	fun aNewSessionIsNeitherRevokedNorRotated() {
		val db = migratedDatabase()
		db.insertSession(db.insertUser("alice"), "access-1", "refresh-1")
		assertEquals(1, db.count("SELECT count(*) FROM sessions WHERE revoked_at IS NULL AND rotated_at IS NULL"))
	}

	@Test
	fun aSessionNeedsAnExistingUser() {
		val db = migratedDatabase()
		assertEquals("23503", sqlStateOf { db.insertSession(Uuid.random(), "access-1", "refresh-1") })
	}

	@Test
	fun deletingAUserDeletesOnlyThatUsersSessions() {
		val db = migratedDatabase()
		val alice = db.insertUser("alice")
		val bob = db.insertUser("bob")
		db.insertSession(alice, "access-1", "refresh-1")
		db.insertSession(alice, "access-2", "refresh-2")
		db.insertSession(bob, "access-3", "refresh-3")

		db.connect().use { c -> c.createStatement().use { it.executeUpdate("DELETE FROM users WHERE username = 'alice'") } }

		assertEquals(1, db.count("SELECT count(*) FROM sessions"))
		assertEquals(1, db.count("SELECT count(*) FROM sessions WHERE access_token_hash = 'access-3'"))
	}

	@Test
	fun tokenHashesAreUnique() {
		val db = migratedDatabase()
		val alice = db.insertUser("alice")
		db.insertSession(alice, "access-1", "refresh-1")
		assertEquals("23505", sqlStateOf { db.insertSession(alice, "access-1", "refresh-2") })
		assertEquals("23505", sqlStateOf { db.insertSession(alice, "access-2", "refresh-1") })
	}

	@Test
	fun everyTimeColumnStoresAnExactMoment() {
		// plain "timestamp" has no time zone, so its meaning would depend on the server's settings
		val exact = migratedDatabase().count(
			"""
			SELECT count(*) FROM information_schema.columns
			WHERE table_name = 'sessions' AND data_type = 'timestamp with time zone'
			AND column_name IN ('access_expires_at', 'refresh_expires_at', 'created_at', 'revoked_at', 'rotated_at')
			""".trimIndent()
		)
		assertEquals(5, exact)
	}

	@Test
	fun lookupsByFamilyAndByUserHaveAnIndex() {
		val db = migratedDatabase()
		for (column in listOf("family_id", "user_id")) {
			val indexes = db.count("SELECT count(*) FROM pg_indexes WHERE tablename = 'sessions' AND indexdef LIKE '%($column)%'")
			assertTrue(indexes >= 1, "no index on $column")
		}
	}
}
