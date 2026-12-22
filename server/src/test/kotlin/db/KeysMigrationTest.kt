package db

import TestDatabase
import migratedDatabase
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.uuid.Uuid

/**
 * Step P5a of PostgreSQL: key bundles and one-time prekeys (migration V3), with plain JDBC.
 * SQLState 23503 = foreign_key_violation, 23505 = unique_violation.
 */
class KeysMigrationTest {
	private fun TestDatabase.run(sql: String): Int =
		connect().use { c -> c.createStatement().use { it.executeUpdate(sql) } }

	private fun TestDatabase.count(table: String): Int = connect().use { c ->
		c.createStatement().use { st ->
			st.executeQuery("SELECT count(*) FROM $table").use { rs -> rs.next(); rs.getInt(1) }
		}
	}

	private fun TestDatabase.insertUser(username: String): Uuid {
		val id = Uuid.random()
		run("INSERT INTO users (id, username, password_hash) VALUES ('$id', '$username', 'HASH')")
		return id
	}

	private fun TestDatabase.insertBundle(userId: Uuid) = run(
		"""
		INSERT INTO key_bundles (user_id, suite, identity_signing_key, identity_agreement_key,
			identity_agreement_signature, signed_prekey_id, signed_prekey, signed_prekey_signature)
		VALUES ('$userId', 1, 'sig', 'agree', 'agreeSig', 1, 'spk', 'spkSig')
		""".trimIndent()
	)

	private fun TestDatabase.insertPrekey(userId: Uuid, prekeyId: Int) =
		run("INSERT INTO one_time_prekeys (user_id, prekey_id, public_key) VALUES ('$userId', $prekeyId, 'opk')")

	private fun sqlStateOf(block: () -> Unit): String? = assertFailsWith<SQLException> { block() }.sqlState

	@Test
	fun aBundleNeedsAnExistingUser() {
		val db = migratedDatabase()
		assertEquals("23503", sqlStateOf { db.insertBundle(Uuid.random()) })
	}

	@Test
	fun aUserHasAtMostOneBundle() {
		val db = migratedDatabase()
		val alice = db.insertUser("alice")
		db.insertBundle(alice)
		assertEquals("23505", sqlStateOf { db.insertBundle(alice) })
	}

	@Test
	fun aPrekeyNeedsABundle() {
		val db = migratedDatabase()
		val alice = db.insertUser("alice")      // the user exists, the bundle doesn't
		assertEquals("23503", sqlStateOf { db.insertPrekey(alice, 1) })
	}

	@Test
	fun prekeyIdsAreUniquePerUserOnly() {
		val db = migratedDatabase()
		val alice = db.insertUser("alice").also { db.insertBundle(it) }
		val bob = db.insertUser("bob").also { db.insertBundle(it) }
		db.insertPrekey(alice, 1)
		db.insertPrekey(alice, 2)
		db.insertPrekey(bob, 1)                 // every client numbers its own prekeys from the start

		assertEquals("23505", sqlStateOf { db.insertPrekey(alice, 1) })
	}

	@Test
	fun deletingABundleDeletesItsPrekeys() {
		val db = migratedDatabase()
		val alice = db.insertUser("alice").also { db.insertBundle(it) }
		db.insertPrekey(alice, 1)

		db.run("DELETE FROM key_bundles WHERE user_id = '$alice'")

		assertEquals(0, db.count("one_time_prekeys"))
		assertEquals(1, db.count("users"))
	}

	@Test
	fun deletingAUserDeletesOnlyThatUsersKeys() {
		val db = migratedDatabase()
		for (name in listOf("alice", "bob")) {
			val id = db.insertUser(name)
			db.insertBundle(id)
			db.insertPrekey(id, 1)
		}

		db.run("DELETE FROM users WHERE username = 'alice'")

		assertEquals(1, db.count("key_bundles"))
		assertEquals(1, db.count("one_time_prekeys"))
	}
}
