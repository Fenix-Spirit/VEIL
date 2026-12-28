package keys

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.auth.InMemoryUserRepository
import com.spiritfenix.veil.server.auth.PostgresUserRepository
import com.spiritfenix.veil.server.auth.UserRepository
import com.spiritfenix.veil.server.keys.InMemoryKeyDirectory
import com.spiritfenix.veil.server.keys.KeyDirectory
import com.spiritfenix.veil.server.keys.PostgresKeyDirectory
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import migratedDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.uuid.Uuid

/** The rules every KeyDirectory must follow, whatever it stores keys in. */
abstract class KeyDirectoryContract {
	/** Bundles need a real user in PostgreSQL (foreign key), so both come together. */
	class Stores(val users: UserRepository, val keys: KeyDirectory)

	abstract fun newStores(): Stores

	private suspend fun Stores.newUserId(username: String = "alice"): Uuid =
		assertNotNull(users.createUser(username, "HASH")).uuid

	private fun prekeys(range: IntRange, tag: String = "a") = range.map { OneTimePrekey(it, "opk-$tag-$it") }

	// every value is different, so two swapped columns can't go unnoticed
	private fun bundle(prekeyCount: Int, tag: String = "a") = KeyBundle(
		identitySigningKey = "sig-$tag",
		identityAgreementKey = "agree-$tag",
		identityAgreementSignature = "agreeSig-$tag",
		signedPrekey = SignedPrekey(7, "spk-$tag", "spkSig-$tag"),
		oneTimePrekeys = prekeys(1..prekeyCount, tag),
		suite = 3,
	)

	/** Fetches until the pool is empty and returns every prekey that was handed out. */
	private suspend fun KeyDirectory.drain(user: Uuid): List<OneTimePrekey> {
		val taken = mutableListOf<OneTimePrekey>()
		while (true) taken += assertNotNull(fetch(user)).oneTimePrekeys.firstOrNull() ?: return taken
	}

	@Test
	fun aUserWithoutABundleGetsNull() = runTest {
		val stores = newStores()
		assertNull(stores.keys.fetch(stores.newUserId()))
		assertNull(stores.keys.fetch(Uuid.random()))
	}

	@Test
	fun everyFieldOfTheBundleSurvives() = runTest {
		val stores = newStores()
		val user = stores.newUserId()
		val published = bundle(prekeyCount = 1)
		stores.keys.publish(user, published)
		assertEquals(published, stores.keys.fetch(user))
	}

	@Test
	fun eachPrekeyIsHandedOutOnceAndTheBundleOutlivesThem() = runTest {
		val stores = newStores()
		val user = stores.newUserId()
		stores.keys.publish(user, bundle(prekeyCount = 3))

		val taken = (1..3).map { assertNotNull(stores.keys.fetch(user)).oneTimePrekeys.single() }
		assertEquals(prekeys(1..3).toSet(), taken.toSet())

		assertEquals(bundle(prekeyCount = 0), stores.keys.fetch(user))
	}

	@Test
	fun usersDoNotShareKeys() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		stores.keys.publish(alice, bundle(2, "alice"))
		stores.keys.publish(bob, bundle(2, "bob"))

		assertEquals(prekeys(1..2, "alice").toSet(), stores.keys.drain(alice).toSet())
		assertEquals(prekeys(1..2, "bob").toSet(), stores.keys.drain(bob).toSet())
	}

	@Test
	fun publishingAgainReplacesTheBundleAndAllOldPrekeys() = runTest {
		val stores = newStores()
		val user = stores.newUserId()
		stores.keys.publish(user, bundle(5, "old"))
		stores.keys.publish(user, bundle(2, "new"))

		assertEquals(prekeys(1..2, "new").toSet(), stores.keys.drain(user).toSet())
		assertEquals("sig-new", stores.keys.fetch(user)?.identitySigningKey)
	}

	@Test
	fun addedPrekeysJoinThePool() = runTest {
		val stores = newStores()
		val user = stores.newUserId()
		stores.keys.publish(user, bundle(2))

		assertEquals(5, stores.keys.addOneTimePrekeys(user, prekeys(10..12)))
		assertEquals((prekeys(1..2) + prekeys(10..12)).toSet(), stores.keys.drain(user).toSet())
	}

	@Test
	fun aRejectedUploadAddsNothing() = runTest {
		val stores = newStores()
		val user = stores.newUserId()
		assertNull(stores.keys.addOneTimePrekeys(user, prekeys(1..3)), "no bundle yet")

		stores.keys.publish(user, bundle(90))
		assertNull(stores.keys.addOneTimePrekeys(user, prekeys(90..92)), "id 90 is already in the pool")
		assertNull(stores.keys.addOneTimePrekeys(user, prekeys(200..210)), "101 is over the limit")

		assertEquals(prekeys(1..90).toSet(), stores.keys.drain(user).toSet())
	}

	@Test
	fun theCountFollowsWhatIsHandedOutAndAdded() = runTest {
		val stores = newStores()
		val user = stores.newUserId()
		stores.keys.publish(user, bundle(3))
		assertEquals(3, stores.keys.oneTimePrekeyCount(user))

		stores.keys.fetch(user)
		assertEquals(2, stores.keys.oneTimePrekeyCount(user))

		stores.keys.addOneTimePrekeys(user, prekeys(10..11))
		assertEquals(4, stores.keys.oneTimePrekeyCount(user))
	}

	@Test
	fun countingHandsNothingOut() = runTest {
		val stores = newStores()
		val user = stores.newUserId()
		stores.keys.publish(user, bundle(2))

		repeat(3) { assertEquals(2, stores.keys.oneTimePrekeyCount(user)) }

		assertEquals(prekeys(1..2).toSet(), stores.keys.drain(user).toSet())
	}

	@Test
	fun eachUserHasTheirOwnCountAndWithoutKeysItIsZero() = runTest {
		val stores = newStores()
		val alice = stores.newUserId("alice")
		val bob = stores.newUserId("bob")
		stores.keys.publish(alice, bundle(2, "alice"))

		assertEquals(2, stores.keys.oneTimePrekeyCount(alice))
		assertEquals(0, stores.keys.oneTimePrekeyCount(bob))
		assertEquals(0, stores.keys.oneTimePrekeyCount(Uuid.random()))
	}

	@Test
	fun parallelFetchesNeverHandOutTheSamePrekeyTwice() = runBlocking<Unit> {
		val stores = newStores()
		repeat(5) { round ->
			val user = stores.newUserId("user$round")
			stores.keys.publish(user, bundle(20))
			val startGun = CompletableDeferred<Unit>()
			val fetches = (1..40).map {
				async(Dispatchers.Default) {
					startGun.await()
					assertNotNull(stores.keys.fetch(user)).oneTimePrekeys
				}
			}
			startGun.complete(Unit)

			val taken = fetches.awaitAll().flatten()
			assertEquals(20, taken.size, "round $round: every prekey is handed out exactly once")
			assertEquals(prekeys(1..20).toSet(), taken.toSet(), "round $round")
		}
	}

	@Test
	fun parallelUploadsCannotPassTheLimit() = runBlocking<Unit> {
		val stores = newStores()
		repeat(5) { round ->
			val user = stores.newUserId("user$round")
			stores.keys.publish(user, bundle(95))
			val startGun = CompletableDeferred<Unit>()
			val uploads = (1..20).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					stores.keys.addOneTimePrekeys(user, prekeys((1000 + i)..(1000 + i)))
				}
			}
			startGun.complete(Unit)

			assertEquals(5, uploads.awaitAll().filterNotNull().size, "round $round: only 5 places were left")
		}
	}
}

class InMemoryKeyDirectoryContractTest : KeyDirectoryContract() {
	override fun newStores() = Stores(InMemoryUserRepository(), InMemoryKeyDirectory())
}

class PostgresKeyDirectoryTest : KeyDirectoryContract() {
	override fun newStores(): Stores {
		val database = migratedDatabase().exposed()
		return Stores(PostgresUserRepository(database), PostgresKeyDirectory(database))
	}
}
