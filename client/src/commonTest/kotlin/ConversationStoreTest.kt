import com.spiritfenix.veil.client.CONVERSATION_INDEX_ID
import com.spiritfenix.veil.client.Conversation
import com.spiritfenix.veil.client.ConversationStore
import com.spiritfenix.veil.client.base64ToBytes
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.*

/** Lets other coroutines run in the middle of every operation, like a real disk does. */
private class SlowVault(private val vault: KeyVault) : KeyVault {
	override suspend fun put(id: String, key: ByteArray) { yield(); vault.put(id, key) }
	override suspend fun get(id: String): ByteArray? = vault.get(id).also { yield() }
	override suspend fun destroy(id: String) { yield(); vault.destroy(id) }
}

/** The app "crashes" after [allowedPuts] writes. */
private class CrashingVault(private val vault: KeyVault, private var allowedPuts: Int) : KeyVault {
	override suspend fun put(id: String, key: ByteArray) {
		if (allowedPuts-- <= 0) error("crash")
		vault.put(id, key)
	}
	override suspend fun get(id: String) = vault.get(id)
	override suspend fun destroy(id: String) = vault.destroy(id)
}

/**
 * Step C6c, part 2: conversations are saved in the vault, one for each contact and device.
 * Each has a random id, and one encrypted entry (the index) says who each id belongs to.
 * [FakeDisk] is in KeyStoreTest.kt.
 */
class ConversationStoreTest {

	private suspend fun newConversation() = Conversation.start(newOwnKeys(), newOwnKeys().asFetchedBundle())

	@Test
	fun anUnknownContactHasNoConversation() = runTest {
		val store = ConversationStore(FakeDisk().openVault())
		assertNull(store.load("bob@server", "phone"))
		assertEquals(emptyList(), store.list())
	}

	@Test
	fun aConversationContinuesAfterARestart() = runTest {
		val disk = FakeDisk()
		val bobKeys = newOwnKeys()
		val alice = Conversation.start(newOwnKeys(), bobKeys.asFetchedBundle())
		val first = alice.sendText("hi Bob")
		val bob = Conversation.answer(bobKeys, first.hdr)
		assertEquals("hi Bob", bob.readText(first))
		ConversationStore(disk.openVault()).save("bob@server", "phone", alice)

		val restored = assertNotNull(ConversationStore(disk.openVault()).load("bob@server", "phone"))

		assertEquals("still here", bob.readText(restored.sendText("still here")))
		assertEquals("me too", restored.readText(bob.sendText("me too")))
	}

	@Test
	fun savingAgainReplacesTheOldState() = runTest {
		val disk = FakeDisk()
		val store = ConversationStore(disk.openVault())
		val alice = newConversation()
		store.save("bob@server", "phone", alice)
		val filesAfterTheFirstSave = disk.files.size
		repeat(3) { alice.sendText("m$it") }
		store.save("bob@server", "phone", alice)

		assertEquals(3, assertNotNull(store.load("bob@server", "phone")).sendText("m3").hdr.n)
		assertEquals(1, store.list().size)
		assertEquals(filesAfterTheFirstSave, disk.files.size, "the same conversation keeps its id")
	}

	@Test
	fun everyContactAndDeviceHasItsOwnConversation() = runTest {
		val store = ConversationStore(FakeDisk().openVault())
		val owners = listOf("bob@server" to "phone", "bob@server" to "laptop", "carol@server" to "phone")
		for ((number, owner) in owners.withIndex()) {
			val conversation = newConversation()
			repeat(number) { conversation.sendText("m") }       // a different counter for each one
			store.save(owner.first, owner.second, conversation)
		}

		for ((number, owner) in owners.withIndex()) {
			val loaded = assertNotNull(store.load(owner.first, owner.second), "$owner")
			assertEquals(number, loaded.sendText("m").hdr.n, "$owner")
		}
		assertNull(store.load("carol@server", "laptop"))
		assertEquals(owners.toSet(), store.list().map { it.contact to it.device }.toSet())
	}

	@Test
	fun theFileNamesDoNotSayWhoTheContactIs() = runTest {
		val disk = FakeDisk()
		ConversationStore(disk.openVault()).save("bob@server", "phone", newConversation())

		val ids = disk.files.keys.filter { it.startsWith("entry-") }
			.map { it.removePrefix("entry-").base64ToBytes().decodeToString() }
		assertEquals(2, ids.size, "the index and one conversation")
		for (id in ids) assertFalse("bob" in id || "phone" in id, "readable without the passphrase: $id")
	}

	@Test
	fun conversationsSavedAtTheSameTimeAreAllKept() = runTest {
		val store = ConversationStore(SlowVault(FakeDisk().openVault()))
		val conversation = newConversation()
		coroutineScope {
			repeat(10) { launch { store.save("user$it@server", "phone", conversation) } }
		}
		assertEquals(10, store.list().size)
	}

	@Test
	fun aCrashNeverLeavesAnIndexEntryWithoutItsConversation() = runTest {
		val disk = FakeDisk()
		val store = ConversationStore(CrashingVault(disk.openVault(), allowedPuts = 1))
		assertFailsWith<IllegalStateException> { store.save("bob@server", "phone", newConversation()) }

		val afterRestart = ConversationStore(disk.openVault())
		assertEquals(emptyList(), afterRestart.list())
		assertNull(afterRestart.load("bob@server", "phone"))
	}

	@Test
	fun anIndexFromANewerVersionIsRefused() = runTest {
		val vault = FakeDisk().openVault()
		val store = ConversationStore(vault)
		store.save("bob@server", "phone", newConversation())
		val text = assertNotNull(vault.get(CONVERSATION_INDEX_ID)).decodeToString()
		assertTrue("\"v\":1" in text, "the saved data must say which format it uses")
		vault.put(CONVERSATION_INDEX_ID, text.replace("\"v\":1", "\"v\":2").encodeToByteArray())

		assertFailsWith<IllegalStateException> { store.list() }
	}
}
