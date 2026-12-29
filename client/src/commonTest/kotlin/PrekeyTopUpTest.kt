import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.toBase64
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C17d, part 3: new one-time prekeys are made and saved on the device.
 * [FakeDisk] is in KeyStoreTest.kt, the other helpers are in ClientTestSupport.kt.
 */
class PrekeyTopUpTest {

	private suspend fun diskWithKeys(): FakeDisk {
		val disk = FakeDisk()
		KeyStore(disk.openVault()).saveOwnKeys(newOwnKeys(oneTimePrekeyCount = 3))
		return disk
	}

	private suspend fun FakeDisk.savedKeys() = assertNotNull(KeyStore(openVault()).loadOwnKeys())

	@Test
	fun theNewPrekeysAreSavedAfterTheOldOnes() = runTest {
		val disk = diskWithKeys()

		val added = KeyStore(disk.openVault()).addOneTimePrekeys(2)

		assertEquals(listOf(4, 5), added.map { it.id })
		val saved = disk.savedKeys()
		assertEquals(setOf(1, 2, 3, 4, 5), saved.oneTimePrekeys.keys)
		for (prekey in added) {
			assertEquals(prekey.publicKey, assertNotNull(saved.oneTimePrekeys[prekey.id]).publicKey.toBase64())
		}
	}

	@Test
	fun someoneCanWriteUsingANewPrekey() = runTest {
		val disk = diskWithKeys()
		val added = KeyStore(disk.openVault()).addOneTimePrekeys(1)
		val fetched = disk.savedKeys().asFetchedBundle().copy(oneTimePrekey = added.single())

		val first = Conversation.start(newOwnKeys(), fetched).sendText("hi Bob")

		assertEquals("hi Bob", Conversation.answer(disk.savedKeys(), first.hdr).readText(first))
	}

	@Test
	fun anIdIsNeverUsedTwice() = runTest {
		// the server may have handed out 3 to someone whose message has not arrived yet
		val disk = diskWithKeys()
		val store = KeyStore(disk.openVault())
		store.deleteOneTimePrekey(3)

		assertEquals(listOf(4), store.addOneTimePrekeys(1).map { it.id })
		store.deleteOneTimePrekey(4)

		assertEquals(listOf(5), KeyStore(disk.openVault()).addOneTimePrekeys(1).map { it.id }, "after a restart")
	}

	@Test
	fun prekeysThatCouldNotBeSavedAreNotReturned() = runTest {
		val disk = diskWithKeys()
		val store = KeyStore(CrashingVault(disk.openVault(), allowedPuts = 0))

		assertFailsWith<IllegalStateException> { store.addOneTimePrekeys(2) }
	}

	@Test
	fun twoTopUpsAtTheSameTimeGetDifferentIds() = runTest {
		val disk = diskWithKeys()
		val store = KeyStore(SlowVault(disk.openVault()))

		val added = coroutineScope { List(2) { async { store.addOneTimePrekeys(2) } }.awaitAll() }.flatten()

		assertEquals(setOf(4, 5, 6, 7), added.map { it.id }.toSet())
		assertEquals((1..7).toSet(), disk.savedKeys().oneTimePrekeys.keys)
	}
}
