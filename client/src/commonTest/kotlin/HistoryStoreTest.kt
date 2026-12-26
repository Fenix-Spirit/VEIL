import com.spiritfenix.veil.client.HISTORY_INDEX_ID
import com.spiritfenix.veil.client.HistoryStore
import com.spiritfenix.veil.client.StoredMessage
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Remembers the id of every write, in order. */
private class RecordingVault(private val vault: KeyVault) : KeyVault {
	val writes = mutableListOf<String>()
	override suspend fun put(id: String, key: ByteArray) {
		writes += id
		vault.put(id, key)
	}
	override suspend fun get(id: String) = vault.get(id)
	override suspend fun destroy(id: String) = vault.destroy(id)
}

/**
 * Step C16a: messages are saved in the vault, one entry for each message.
 * One more encrypted entry (the index) says which contact each history belongs to and how long it is.
 */
class HistoryStoreTest {
	private val bob = "bob@server"
	private val carol = "carol@server"

	private fun message(text: String?, fromMe: Boolean = false) =
		StoredMessage(id = "id of $text", fromMe = fromMe, timestampMillis = 1_000, text = text)

	private suspend fun HistoryStore.texts(contact: String, limit: Int = 50) = latest(contact, limit).map { it.text }

	@Test
	fun aNewContactHasNoMessages() = runTest {
		assertEquals(emptyList(), HistoryStore(FakeDisk().openVault()).latest(bob, 50))
	}

	@Test
	fun messagesComeBackCompleteAndInOrderAfterARestart() = runTest {
		val disk = FakeDisk()
		val messages = listOf(
			message("hi Alice"),
			message("hi Bob", fromMe = true),
			message(null), // a message that couldn't be read
		)
		val store = HistoryStore(disk.openVault())
		for (message in messages) store.append(bob, message)

		assertEquals(messages, HistoryStore(disk.openVault()).latest(bob, 50))
	}

	@Test
	fun aLimitGivesOnlyTheNewestMessages() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		for (number in 1..5) store.append(bob, message("$number"))

		assertEquals(listOf("4", "5"), store.texts(bob, limit = 2))
	}

	@Test
	fun everyContactHasItsOwnHistory() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, message("from Bob"))
		store.append(carol, message("from Carol"))
		store.append(bob, message("Bob again"))

		assertEquals(listOf("from Bob", "Bob again"), store.texts(bob))
		assertEquals(listOf("from Carol"), store.texts(carol))
	}

	@Test
	fun aNewMessageDoesNotRewriteTheOldOnes() = runTest {
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)
		for (number in 1..10) store.append(bob, message("$number"))
		val before = vault.writes.toSet()
		vault.writes.clear()

		store.append(bob, message("11"))

		assertEquals(2, vault.writes.size, "one write for the message and one for the index")
		assertEquals(HISTORY_INDEX_ID, vault.writes.last(), "the message must be saved before the index")
		assertFalse(vault.writes.first() in before, "the new message needs its own entry")
	}

	@Test
	fun messagesSavedAtTheSameTimeAreAllKept() = runTest {
		// for example, Bob's message arrives while the user is sending one
		val store = HistoryStore(SlowVault(FakeDisk().openVault()))

		coroutineScope {
			for (number in 1..5) launch { store.append(bob, message("$number")) }
		}

		assertEquals(setOf<String?>("1", "2", "3", "4", "5"), store.texts(bob).toSet())
	}

	@Test
	fun aCrashBetweenTheTwoWritesDamagesNothing() = runTest {
		val disk = FakeDisk()
		HistoryStore(disk.openVault()).append(bob, message("one"))
		// one write is allowed: the message. The index is never updated.
		val crashing = HistoryStore(CrashingVault(disk.openVault(), allowedPuts = 1))
		assertFailsWith<IllegalStateException> { crashing.append(bob, message("two")) }

		val afterTheRestart = HistoryStore(disk.openVault())
		assertEquals(listOf<String?>("one"), afterTheRestart.texts(bob))
		afterTheRestart.append(bob, message("two"))
		assertEquals(listOf<String?>("one", "two"), afterTheRestart.texts(bob))
	}

	@Test
	fun theDiskShowsNeitherTheTextNorTheContact() = runTest {
		val disk = FakeDisk()
		val vault = RecordingVault(disk.openVault())
		HistoryStore(vault).append(bob, message("meet me at noon"))

		val everything = disk.files.values.joinToString("\n") { it.decodeToString() }
		assertFalse("noon" in everything)
		// the vault hides the content of an entry, but not its id
		assertTrue(vault.writes.none { "bob" in it }, "an id must not say who the contact is")
	}

	@Test
	fun printingAMessageDoesNotShowItsText() {
		assertFalse("noon" in message("meet me at noon").copy(id = "1").toString())
	}

	@Test
	fun aFormatFromANewerVersionIsRefused() = runTest {
		val vault = FakeDisk().openVault()
		val store = HistoryStore(vault)
		store.append(bob, message("hi"))
		val text = assertNotNull(vault.get(HISTORY_INDEX_ID)).decodeToString()
		assertTrue("\"v\":1" in text, "the saved data must say which format it uses")
		vault.put(HISTORY_INDEX_ID, text.replace("\"v\":1", "\"v\":2").encodeToByteArray())

		assertFailsWith<IllegalStateException> { store.latest(bob, 50) }
	}
}
