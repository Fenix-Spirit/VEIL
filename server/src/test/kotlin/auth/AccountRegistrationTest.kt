package auth

import TestDatabase
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.auth.AcceptedTerms
import com.spiritfenix.veil.server.auth.AccountRegistration
import com.spiritfenix.veil.server.auth.InMemoryAccountRegistration
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.PostgresAccountRegistration
import com.spiritfenix.veil.server.auth.PostgresUserRepository
import com.spiritfenix.veil.server.auth.UserRepository
import com.spiritfenix.veil.server.keys.InMemoryKeyDirectory
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.keys.PostgresKeyDirectory
import kotlinx.coroutines.test.runTest
import migratedDatabase
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Registering creates the user, publishes the key bundle and records the terms, as one operation. */
abstract class AccountRegistrationContract {
	class Stores(val accounts: AccountRegistration, val users: UserRepository, val keys: KeyDirectory)

	abstract fun newStores(): Stores

	protected val terms = AcceptedTerms(version = 3, acceptedAt = Instant.parse("2026-12-22T10:00:00Z"))

	protected fun bundle(tag: String, prekeyIds: List<Int> = listOf(1)) = KeyBundle(
		identitySigningKey = "sig-$tag",
		identityAgreementKey = "agree-$tag",
		identityAgreementSignature = "agreeSig-$tag",
		signedPrekey = SignedPrekey(1, "spk-$tag", "spkSig-$tag"),
		oneTimePrekeys = prekeyIds.map { OneTimePrekey(it, "opk-$tag-$it") },
		suite = 1,
	)

	@Test
	fun registeringStoresTheUserAndTheKeys() = runTest {
		val stores = newStores()
		val alice = assertNotNull(stores.accounts.register("alice", "HASH-A", bundle("a"), terms))

		assertEquals("alice", alice.username)
		assertEquals("HASH-A", alice.passwordHash)
		assertEquals(alice, stores.users.findUser("alice"))
		assertEquals(bundle("a"), stores.keys.fetch(alice.uuid))
	}

	@Test
	fun aTakenNameReturnsNullAndLeavesTheFirstAccountAlone() = runTest {
		val stores = newStores()
		val alice = assertNotNull(stores.accounts.register("alice", "HASH-A", bundle("a"), terms))

		assertNull(stores.accounts.register("alice", "HASH-B", bundle("b"), terms))

		assertEquals(alice, stores.users.findUser("alice"))
		assertEquals(bundle("a"), stores.keys.fetch(alice.uuid))
	}
}

class InMemoryAccountRegistrationTest : AccountRegistrationContract() {
	override fun newStores(): Stores {
		val users = InMemoryUserRepository()
		val keys = InMemoryKeyDirectory()
		return Stores(InMemoryAccountRegistration(users, keys), users, keys)
	}
}

class PostgresAccountRegistrationTest : AccountRegistrationContract() {
	private val db: TestDatabase by lazy { migratedDatabase() }

	override fun newStores(): Stores {
		val database = db.exposed()
		return Stores(
			PostgresAccountRegistration(database),
			PostgresUserRepository(database),
			PostgresKeyDirectory(database),
		)
	}

	/** Every stored acceptance as (user id, version, moment). */
	private fun acceptances(): List<Triple<String, Int, Instant>> = db.connect().use { c ->
		c.createStatement().use { st ->
			st.executeQuery("SELECT user_id, version, accepted_at FROM terms_acceptances").use { rs ->
				buildList {
					while (rs.next()) {
						val moment = rs.getObject("accepted_at", OffsetDateTime::class.java).toInstant()
						add(Triple(rs.getString("user_id"), rs.getInt("version"), moment))
					}
				}
			}
		}
	}

	@Test
	fun registeringRecordsWhichTermsWereAcceptedAndWhen() = runTest {
		val alice = assertNotNull(newStores().accounts.register("alice", "HASH-A", bundle("a"), terms))
		assertEquals(listOf(Triple(alice.uuid.toString(), 3, terms.acceptedAt)), acceptances())
	}

	@Test
	fun deletingTheUserDeletesTheAcceptance() = runTest {
		newStores().accounts.register("alice", "HASH-A", bundle("a"), terms)
		db.connect().use { c -> c.createStatement().use { it.executeUpdate("DELETE FROM users") } }
		assertEquals(emptyList(), acceptances())
	}

	@Test
	fun ifTheKeysCannotBeStoredNothingIsStored() = runTest {
		val stores = newStores()
		// two prekeys with the same id break the primary key, AFTER the user row was inserted
		assertFails { stores.accounts.register("alice", "HASH-A", bundle("broken", prekeyIds = listOf(1, 1)), terms) }

		assertNull(stores.users.findUser("alice"), "the user must be rolled back too")
		assertEquals(emptyList(), acceptances())
		assertNotNull(stores.accounts.register("alice", "HASH-A", bundle("a"), terms), "the name must still be free")
	}
}
