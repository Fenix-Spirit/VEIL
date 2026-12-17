package keys

import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey
import com.spiritfenix.veil.server.keys.InMemoryKeyDirectory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class InMemoryKeyDirectoryTest {
	private fun bundle(prekeyCount: Int, tag: String = "a") = KeyBundle(
		identitySigningKey = "sig-$tag",
		identityAgreementKey = "agree-$tag",
		identityAgreementSignature = "agreeSig-$tag",
		signedPrekey = SignedPrekey(1, "spk-$tag", "spkSig-$tag"),
		oneTimePrekeys = (1..prekeyCount).map { OneTimePrekey(it, "opk-$tag-$it") },
		suite = 1,
	)

	@Test
	fun anUnknownUserHasNoBundle() = runTest {
		assertNull(InMemoryKeyDirectory().fetch(Uuid.random()))
	}

	@Test
	fun fetchReturnsTheIdentityKeysAndExactlyOneOneTimePrekey() = runTest {
		val directory = InMemoryKeyDirectory()
		val user = Uuid.random()
		val published = bundle(prekeyCount = 5)
		directory.publish(user, published)

		val fetched = directory.fetch(user)!!
		assertEquals(published.identitySigningKey, fetched.identitySigningKey)
		assertEquals(published.identityAgreementKey, fetched.identityAgreementKey)
		assertEquals(published.identityAgreementSignature, fetched.identityAgreementSignature)
		assertEquals(published.signedPrekey, fetched.signedPrekey)
		assertEquals(published.suite, fetched.suite)
		assertEquals(1, fetched.oneTimePrekeys.size)
		assertTrue(fetched.oneTimePrekeys.single() in published.oneTimePrekeys)
	}

	@Test
	fun eachFetchConsumesADifferentPrekeyUntilTheyRunOut() = runTest {
		val directory = InMemoryKeyDirectory()
		val user = Uuid.random()
		directory.publish(user, bundle(prekeyCount = 3))

		val handedOut = (1..3).map { directory.fetch(user)!!.oneTimePrekeys.single() }
		assertEquals(3, handedOut.toSet().size)

		val afterExhaustion = directory.fetch(user)!!
		assertEquals(emptyList(), afterExhaustion.oneTimePrekeys)
		assertEquals("sig-a", afterExhaustion.identitySigningKey)
	}

	@Test
	fun fetchingOneUserNeverTouchesAnother() = runTest {
		val directory = InMemoryKeyDirectory()
		val alice = Uuid.random()
		val bob = Uuid.random()
		directory.publish(alice, bundle(prekeyCount = 1, tag = "alice"))
		directory.publish(bob, bundle(prekeyCount = 1, tag = "bob"))

		directory.fetch(alice)
		assertEquals("opk-bob-1", directory.fetch(bob)!!.oneTimePrekeys.single().publicKey)
	}

	@Test
	fun publishingAgainReplacesTheOldBundle() = runTest {
		val directory = InMemoryKeyDirectory()
		val user = Uuid.random()
		directory.publish(user, bundle(prekeyCount = 2, tag = "old"))
		directory.publish(user, bundle(prekeyCount = 2, tag = "new"))

		val fetched = directory.fetch(user)!!
		assertEquals("sig-new", fetched.identitySigningKey)
		assertTrue(fetched.oneTimePrekeys.single().publicKey.startsWith("opk-new-"))
	}

	@Test
	fun parallelFetchesNeverHandOutTheSamePrekeyTwice() = runBlocking {
		repeat(50) { round ->
			val directory = InMemoryKeyDirectory()
			val user = Uuid.random()
			directory.publish(user, bundle(prekeyCount = 50))
			val startGun = CompletableDeferred<Unit>()

			val results = (1..200).map {
				async(Dispatchers.Default) {
					startGun.await()
					directory.fetch(user)!!.oneTimePrekeys
				}
			}
			startGun.complete(Unit)

			val handedOut = results.awaitAll().flatten()
			assertEquals(50, handedOut.size, "round $round: every prekey is handed out once")
			assertEquals(50, handedOut.toSet().size, "round $round: no prekey is handed out twice")
		}
	}
}