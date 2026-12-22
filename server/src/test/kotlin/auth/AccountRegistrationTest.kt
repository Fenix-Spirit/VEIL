package auth

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Registering creates the user AND publishes the key bundle, as one operation. */
abstract class AccountRegistrationContract {
	class Stores(val accounts: AccountRegistration, val users: UserRepository, val keys: KeyDirectory)

	abstract fun newStores(): Stores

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
		val alice = assertNotNull(stores.accounts.register("alice", "HASH-A", bundle("a")))

		assertEquals("alice", alice.username)
		assertEquals("HASH-A", alice.passwordHash)
		assertEquals(alice, stores.users.findUser("alice"))
		assertEquals(bundle("a"), stores.keys.fetch(alice.uuid))
	}

	@Test
	fun aTakenNameReturnsNullAndLeavesTheFirstAccountAlone() = runTest {
		val stores = newStores()
		val alice = assertNotNull(stores.accounts.register("alice", "HASH-A", bundle("a")))

		assertNull(stores.accounts.register("alice", "HASH-B", bundle("b")))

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
	override fun newStores(): Stores {
		val database = migratedDatabase().exposed()
		return Stores(
			PostgresAccountRegistration(database),
			PostgresUserRepository(database),
			PostgresKeyDirectory(database),
		)
	}

	@Test
	fun ifTheKeysCannotBeStoredTheUserIsNotCreatedEither() = runTest {
		val stores = newStores()
		// two prekeys with the same id break the primary key, AFTER the user row was inserted
		assertFails { stores.accounts.register("alice", "HASH-A", bundle("broken", prekeyIds = listOf(1, 1))) }

		assertNull(stores.users.findUser("alice"), "the user must be rolled back too")
		assertNotNull(stores.accounts.register("alice", "HASH-A", bundle("a")), "the name must still be free")
	}
}
