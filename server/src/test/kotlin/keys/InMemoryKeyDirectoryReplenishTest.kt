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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class InMemoryKeyDirectoryReplenishTest {
	private fun prekeys(range: IntRange) = range.map { OneTimePrekey(it, "opk$it") }

	private fun bundle(prekeyCount: Int) = KeyBundle(
		"sigkey", "agreekey", "agreesig",
		SignedPrekey(1, "signedprekey", "signedprekeysig"),
		prekeys(1..prekeyCount),
		1,
	)

	private suspend fun InMemoryKeyDirectory.drain(user: Uuid): List<OneTimePrekey> {
		val taken = mutableListOf<OneTimePrekey>()
		while (true) {
			val next = fetch(user)!!.oneTimePrekeys.firstOrNull() ?: break
			taken += next
		}
		return taken
	}

	@Test
	fun addedPrekeysAreHandedOutLikeTheOriginalOnes() = runTest {
		val directory = InMemoryKeyDirectory()
		val user = Uuid.random()
		directory.publish(user, bundle(2))

		assertEquals(5, directory.addOneTimePrekeys(user, prekeys(10..12)))

		assertEquals((prekeys(1..2) + prekeys(10..12)).toSet(), directory.drain(user).toSet())
	}

	@Test
	fun anUnknownUserCannotReceivePrekeys() = runTest {
		assertNull(InMemoryKeyDirectory().addOneTimePrekeys(Uuid.random(), prekeys(1..3)))
	}

	@Test
	fun anIdAlreadyInThePoolRejectsTheWholeUpload() = runTest {
		val directory = InMemoryKeyDirectory()
		val user = Uuid.random()
		directory.publish(user, bundle(3))

		assertNull(directory.addOneTimePrekeys(user, prekeys(3..5)))

		assertEquals(prekeys(1..3).toSet(), directory.drain(user).toSet())
	}

	@Test
	fun thePoolCannotGrowBeyondTheLimit() = runTest {
		val directory = InMemoryKeyDirectory()
		val user = Uuid.random()
		directory.publish(user, bundle(90))

		assertNull(directory.addOneTimePrekeys(user, prekeys(1000..1010)))
		assertEquals(90, directory.drain(user).size)

		directory.publish(user, bundle(90))
		assertEquals(100,directory.addOneTimePrekeys(user, prekeys(1000..1009)))
		assertEquals(100, directory.drain(user).size)
	}

	@Test
	fun addingWhileOthersFetchLosesAndDuplicatesNothing() = runBlocking {
		repeat(30) { round ->
			val directory = InMemoryKeyDirectory()
			val user = Uuid.random()
			directory.publish(user, bundle(50))
			val startGun = CompletableDeferred<Unit>()

			val adders = (0 until 20).map { i ->
				async(Dispatchers.Default) {
					startGun.await()
					directory.addOneTimePrekeys(user, prekeys((1000 + i)..(1000 + i)))
					emptyList<OneTimePrekey>()
				}
			}
			val fetchers = (1..20).map {
				async(Dispatchers.Default) {
					startGun.await()
					directory.fetch(user)!!.oneTimePrekeys
				}
			}
			startGun.complete(Unit)

			val handedOut = (adders + fetchers).awaitAll().flatten()
			val remaining = directory.drain(user)
			val all = handedOut + remaining
			assertEquals(70, all.size, "round $round: nothing lost")
			assertEquals(70, all.toSet().size, "round $round: nothing handed out twice")
		}
	}
}