import com.spiritfenix.veil.client.conversation.CONVERSATION_INDEX_ID
import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.conversation.ConversationStore
import com.spiritfenix.veil.client.base64ToBytes
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C6c, part 2: conversations are saved in the vault, one for each contact and device.
 * Each has a random id, and one encrypted entry (the index) says who each id belongs to.
 * [FakeDisk] is in KeyStoreTest.kt, [SlowVault] and [CrashingVault] in ClientTestSupport.kt.
 */
class ConversationStoreTest {

	private suspend fun newConversation() = Conversation.start(newOwnKeys(), newOwnKeys().asFetchedBundle())

	@Test
	fun anUnknownContactHasNoConversation() = runTest {
		val store = ConversationStore(FakeDisk().openVault())
		assertNull(store.loadAll("bob@server", "phone").singleOrNull())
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

		val restored = assertNotNull(ConversationStore(disk.openVault()).loadAll("bob@server", "phone").singleOrNull())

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

		assertEquals(3, assertNotNull(store.loadAll("bob@server", "phone").singleOrNull()).sendText("m3").hdr.n)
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
			val loaded = assertNotNull(store.loadAll(owner.first, owner.second).singleOrNull(), "$owner")
			assertEquals(number, loaded.sendText("m").hdr.n, "$owner")
		}
		assertNull(store.loadAll("carol@server", "laptop").singleOrNull())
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
		assertNull(afterRestart.loadAll("bob@server", "phone").singleOrNull())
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

	// ---- step C7f, part 1: two conversations with the same contact, when both people wrote first

	@Test
	fun theConversationEachPersonStartedIsKept() = runTest {
		// Bob's device
		val disk = FakeDisk()
		val aliceKeys = newOwnKeys()
		val bobKeys = newOwnKeys()
		val fromAlice = Conversation.start(aliceKeys, bobKeys.asFetchedBundle()).sendText("hi Bob")
		val store = ConversationStore(disk.openVault())
		store.save("alice@server", "phone", Conversation.start(bobKeys, aliceKeys.asFetchedBundle()))
		store.save("alice@server", "phone", Conversation.answer(bobKeys, fromAlice.hdr))

		val loaded = ConversationStore(disk.openVault()).loadAll("alice@server", "phone")

		assertEquals(2, loaded.size)
		assertEquals("hi Bob", loaded.single { !it.startedByMe }.readText(fromAlice))
		val fromBob = loaded.single { it.startedByMe }.sendText("hi Alice")
		assertEquals("hi Alice", Conversation.answer(aliceKeys, fromBob.hdr).readText(fromBob))
	}

	@Test
	fun savingOneOfThemDoesNotChangeTheOther() = runTest {
		val aliceKeys = newOwnKeys()
		val bobKeys = newOwnKeys()
		val fromAlice = Conversation.start(aliceKeys, bobKeys.asFetchedBundle()).sendText("hi Bob")
		val store = ConversationStore(FakeDisk().openVault())
		val started = Conversation.start(bobKeys, aliceKeys.asFetchedBundle())
		store.save("alice@server", "phone", started)
		store.save("alice@server", "phone", Conversation.answer(bobKeys, fromAlice.hdr))

		repeat(3) { started.sendText("m$it") }
		store.save("alice@server", "phone", started)

		val loaded = store.loadAll("alice@server", "phone")
		assertEquals(2, store.list().size)
		assertEquals(3, loaded.single { it.startedByMe }.sendText("m3").hdr.n)
		assertEquals("hi Bob", loaded.single { !it.startedByMe }.readText(fromAlice))
	}
}
