import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.crypto.HandshakeFailed
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C6d: a one-time prekey is deleted from the disk after it was used.
 * [FakeDisk] is in KeyStoreTest.kt, the other helpers are in ClientTestSupport.kt.
 */
class PrekeyDeletionTest {

	@Test
	fun aDeletedPrekeyIsStillGoneAfterARestart() = runTest {
		val disk = FakeDisk()
		val keys = newOwnKeys(oneTimePrekeyCount = 3)
		val store = KeyStore(disk.openVault())
		store.saveOwnKeys(keys)

		store.deleteOneTimePrekey(2)

		val loaded = assertNotNull(KeyStore(disk.openVault()).loadOwnKeys())
		assertEquals(setOf(1, 3), loaded.oneTimePrekeys.keys)
	}

	@Test
	fun nothingElseChanges() = runTest {
		val keys = newOwnKeys(oneTimePrekeyCount = 3)
		val store = KeyStore(FakeDisk().openVault())
		store.saveOwnKeys(keys)

		store.deleteOneTimePrekey(2)

		val loaded = assertNotNull(store.loadOwnKeys())
		val before = keys.toKeyBundle()
		assertEquals(before.copy(oneTimePrekeys = before.oneTimePrekeys.filter { it.id != 2 }), loaded.toKeyBundle())
		assertContentEquals(keys.signing.privateKey, loaded.signing.privateKey)
		assertContentEquals(keys.agreement.privateKey, loaded.agreement.privateKey)
		assertContentEquals(keys.signedPrekey.privateKey, loaded.signedPrekey.privateKey)
	}

	@Test
	fun deletingAPrekeyTwiceIsHarmless() = runTest {
		val store = KeyStore(FakeDisk().openVault())
		store.saveOwnKeys(newOwnKeys(oneTimePrekeyCount = 3))
		repeat(2) { store.deleteOneTimePrekey(2) }
		assertEquals(setOf(1, 3), assertNotNull(store.loadOwnKeys()).oneTimePrekeys.keys)
	}

	@Test
	fun aConversationCannotBeStartedAgainWithADeletedPrekey() = runTest {
		val bobKeys = newOwnKeys()
		val store = KeyStore(FakeDisk().openVault())
		store.saveOwnKeys(bobKeys)
		val first = Conversation.start(newOwnKeys(), bobKeys.asFetchedBundle()).sendText("hi Bob")
		val prekeyId = assertNotNull(assertNotNull(first.hdr.start).opk)

		// before: the message can be read
		assertEquals("hi Bob", Conversation.answer(assertNotNull(store.loadOwnKeys()), first.hdr).readText(first))

		store.deleteOneTimePrekey(prekeyId)

		assertFailsWith<HandshakeFailed> { Conversation.answer(assertNotNull(store.loadOwnKeys()), first.hdr) }
	}

	@Test
	fun prekeysDeletedAtTheSameTimeAreAllGone() = runTest {
		// the first messages of Alice and Carol arrive together
		val store = KeyStore(SlowVault(FakeDisk().openVault()))
		store.saveOwnKeys(newOwnKeys(oneTimePrekeyCount = 5))
		coroutineScope {
			for (id in listOf(1, 2, 4)) launch { store.deleteOneTimePrekey(id) }
		}
		assertEquals(setOf(3, 5), assertNotNull(store.loadOwnKeys()).oneTimePrekeys.keys)
	}

	@Test
	fun deletingAMissingPrekeyWritesNothing() = runTest {
		val disk = FakeDisk()
		KeyStore(disk.openVault()).saveOwnKeys(newOwnKeys(oneTimePrekeyCount = 3))

		// this vault fails at the first write
		KeyStore(CrashingVault(disk.openVault(), allowedPuts = 0)).deleteOneTimePrekey(99)
	}
}
