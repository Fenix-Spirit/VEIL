import com.spiritfenix.veil.client.chat.HISTORY_INDEX_ID
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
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

/** Remembers the id of every write and every read, in order. */
private class RecordingVault(private val vault: KeyVault) : KeyVault {
	val writes = mutableListOf<String>()
	val reads = mutableListOf<String>()
	override suspend fun put(id: String, key: ByteArray) {
		writes += id
		vault.put(id, key)
	}
	override suspend fun get(id: String): ByteArray? {
		reads += id
		return vault.get(id)
	}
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
		// with a limit of 2, a hole left by the crash would push "one" out of the result
		assertEquals(listOf<String?>("one", "two"), afterTheRestart.texts(bob, limit = 2))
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

	// ---- step C16b, part 1: after a crash the server delivers a message again

	@Test
	fun theSameMessageIsNotAddedTwice() = runTest {
		val disk = FakeDisk()
		HistoryStore(disk.openVault()).append(bob, message("hi"))

		val afterTheRestart = HistoryStore(disk.openVault())
		afterTheRestart.append(bob, message("hi"))

		assertEquals(listOf<String?>("hi"), afterTheRestart.texts(bob))
	}

	@Test
	fun severalMessagesDeliveredAgainAreNotAddedTwice() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		val texts = listOf("one", "two", "three")
		repeat(2) {
			for (text in texts) store.append(bob, message(text))
		}

		assertEquals<List<String?>>(texts, store.texts(bob))
	}

	@Test
	fun aContactCannotChangeAnOldMessageByReusingItsId() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, message("I owe you 50 euros").copy(id = "1"))

		store.append(bob, message("I owe you 5 euros").copy(id = "1"))

		assertEquals(listOf<String?>("I owe you 50 euros"), store.texts(bob))
	}

	@Test
	fun aContactWhoUsesTheIdOfMyMessageStillGetsAnOwnEntry() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		val mine = message("hi Bob", fromMe = true).copy(id = "1")
		val his = message("hi Alice").copy(id = "1")
		store.append(bob, mine)
		store.append(bob, his)

		assertEquals(listOf(mine, his), store.latest(bob, 50))
	}

	@Test
	fun addingToALongChatDoesNotReadAllOfIt() = runTest {
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)
		for (number in 1..100) store.append(bob, message("$number"))
		vault.reads.clear()

		store.append(bob, message("101"))

		assertTrue(vault.reads.size <= 25, "it read ${vault.reads.size} entries to add one message")
	}

	// ---- step C16c, part 1: a sent message has a state, so a saved message must be able to change

	private val payload = Payload(PayloadHeader(n = 0, suite = 1), ct = "AAAA")

	/** A message of the user that the server didn't confirm yet. */
	private fun waiting(text: String) = message(text, fromMe = true).copy(sent = false)

	@Test
	fun aReceivedMessageHasNothingLeftToSend() {
		assertTrue(message("hi").sent)
		assertEquals(null, message("hi").payload)
	}

	@Test
	fun aWaitingMessageKeepsItsStateAndPayloadAfterARestart() = runTest {
		val disk = FakeDisk()
		val withoutPayload = waiting("one")
		val withPayload = waiting("two").copy(payload = payload)
		val store = HistoryStore(disk.openVault())
		store.append(bob, withoutPayload)
		store.append(bob, withPayload)

		assertEquals(listOf(withoutPayload, withPayload), HistoryStore(disk.openVault()).latest(bob, 50))
	}

	@Test
	fun anUpdateChangesOnlyThatMessageAndSurvivesARestart() = runTest {
		val disk = FakeDisk()
		val store = HistoryStore(disk.openVault())
		val one = waiting("one")
		val two = waiting("two")
		val three = waiting("three")
		for (message in listOf(one, two, three)) store.append(bob, message)

		store.update(bob, two.id) { it.copy(sent = true) }

		assertEquals(listOf(one, two.copy(sent = true), three), HistoryStore(disk.openVault()).latest(bob, 50))
	}

	@Test
	fun anUpdateWritesOnlyTheEntryOfThatMessage() = runTest {
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)
		val mine = waiting("hi")
		store.append(bob, mine)
		val entry = vault.writes.first()
		vault.writes.clear()

		store.update(bob, mine.id) { it.copy(sent = true) }

		assertEquals(listOf(entry), vault.writes)
	}

	@Test
	fun aContactWhoUsesTheIdOfMyMessageIsNotUpdated() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		val mine = waiting("hi Bob").copy(id = "1")
		val his = message("hi Alice").copy(id = "1")
		store.append(bob, mine)
		store.append(bob, his) // newer than mine, so a search from the end meets it first

		store.update(bob, "1") { it.copy(sent = true, payload = payload) }

		assertEquals(listOf(mine.copy(sent = true, payload = payload), his), store.latest(bob, 50))
	}

	@Test
	fun anOldMessageCanStillBeUpdated() = runTest {
		// "not sent" can stay in the chat for days while the contact keeps writing
		val store = HistoryStore(FakeDisk().openVault())
		val mine = waiting("hi")
		store.append(bob, mine)
		for (number in 1..30) store.append(bob, message("$number"))

		store.update(bob, mine.id) { it.copy(sent = true) }

		assertEquals(mine.copy(sent = true), store.latest(bob, 50).first())
	}

	@Test
	fun updatingANewMessageDoesNotReadTheWholeChat() = runTest {
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)
		for (number in 1..30) store.append(bob, message("$number"))
		val mine = waiting("hi")
		store.append(bob, mine)
		vault.reads.clear()

		store.update(bob, mine.id) { it.copy(sent = true) }

		assertTrue(vault.reads.size <= 3, "it read ${vault.reads.size} entries to change the newest message")
	}

	@Test
	fun updatingAMessageThatDoesNotExistFails() = runTest {
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)
		store.append(bob, waiting("hi"))
		vault.writes.clear()

		assertFailsWith<IllegalStateException> { store.update(bob, "another id") { it.copy(sent = true) } }
		assertFailsWith<IllegalStateException> { store.update(carol, "id of hi") { it.copy(sent = true) } }

		assertEquals(emptyList<String>(), vault.writes)
	}

	@Test
	fun twoUpdatesAtTheSameTimeAreBothKept() = runTest {
		val store = HistoryStore(SlowVault(FakeDisk().openVault()))
		val mine = waiting("hi")
		store.append(bob, mine)

		coroutineScope {
			launch { store.update(bob, mine.id) { it.copy(payload = payload) } }
			launch { store.update(bob, mine.id) { it.copy(sent = true) } }
		}

		assertEquals(listOf(mine.copy(sent = true, payload = payload)), store.latest(bob, 50))
	}

	// ---- step C16c, part 3a: "try again" has only the id of the message

	@Test
	fun myMessageCanBeFoundByItsIdAfterARestart() = runTest {
		val disk = FakeDisk()
		val mine = waiting("hi").copy(payload = payload)
		val store = HistoryStore(disk.openVault())
		store.append(bob, waiting("before"))
		store.append(bob, mine)
		store.append(bob, waiting("after"))

		assertEquals(mine, HistoryStore(disk.openVault()).find(bob, mine.id))
	}

	@Test
	fun findGivesNullWhenThereIsNoSuchMessage() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, waiting("hi"))
		store.append(bob, message("hi Alice").copy(id = "1"))

		assertEquals(null, store.find(bob, "another id"))
		assertEquals(null, store.find(carol, "id of hi"), "that message is in another chat")
		assertEquals(null, store.find(bob, "1"), "Bob's own message can't be sent again")
	}

	// ---- step C16d, part 2a: removing a message

	@Test
	fun aRemovedMessageIsGoneFromTheChatAndFromTheDisk() = runTest {
		val disk = FakeDisk()
		val store = HistoryStore(disk.openVault())
		for (text in listOf("one", "two", "three")) store.append(bob, waiting(text))
		val filesBefore = disk.files.size

		store.remove(bob, "id of two")

		assertEquals(listOf<String?>("one", "three"), HistoryStore(disk.openVault()).texts(bob))
		assertEquals(filesBefore - 1, disk.files.size, "its entry must be destroyed, not only hidden")
	}

	@Test
	fun removedMessagesDoNotCountForTheLimit() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		for (number in 1..5) store.append(bob, waiting("$number"))

		store.remove(bob, "id of 4")
		store.remove(bob, "id of 5")

		assertEquals(listOf<String?>("2", "3"), store.texts(bob, limit = 2))
	}

	@Test
	fun removingTheOnlyMessageForgetsTheContact() = runTest {
		val vault = FakeDisk().openVault()
		val store = HistoryStore(vault)
		store.append(carol, waiting("hi Carol"))
		store.append(bob, waiting("hi Bob"))

		store.remove(bob, "id of hi Bob")

		val index = assertNotNull(vault.get(HISTORY_INDEX_ID)).decodeToString()
		assertFalse("bob" in index, "nothing may be left of a chat that never existed")
		assertEquals(listOf<String?>("hi Carol"), store.texts(carol))
		store.append(bob, waiting("hi again"))
		assertEquals(listOf<String?>("hi again"), store.texts(bob))
	}

	@Test
	fun aCrashWhileRemovingTheOnlyMessageLeavesAnEmptyChat() = runTest {
		val disk = FakeDisk()
		HistoryStore(disk.openVault()).append(bob, waiting("hi"))
		// no write is allowed: the message is destroyed, but the index can't be changed
		val crashing = HistoryStore(CrashingVault(disk.openVault(), allowedPuts = 0))
		assertFailsWith<IllegalStateException> { crashing.remove(bob, "id of hi") }

		val afterTheRestart = HistoryStore(disk.openVault())
		assertEquals(emptyList(), afterTheRestart.texts(bob))
		afterTheRestart.append(bob, waiting("hi again"))
		assertEquals(listOf<String?>("hi again"), afterTheRestart.texts(bob))
	}

	@Test
	fun removingMyMessageKeepsTheOneOfTheContactWithTheSameId() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, waiting("hi Bob").copy(id = "1"))
		store.append(bob, message("hi Alice").copy(id = "1"))

		store.remove(bob, "1")

		assertEquals(listOf<String?>("hi Alice"), store.texts(bob))
	}

	@Test
	fun removingAMessageThatIsAlreadyGoneDoesNothing() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, waiting("one"))
		store.append(bob, waiting("two"))

		repeat(2) { store.remove(bob, "id of two") }
		store.remove(carol, "id of one")

		assertEquals(listOf<String?>("one"), store.texts(bob))
	}

	// ---- step C16d, part 2b: the last message of every chat

	@Test
	fun theLastMessagesAreFoundWithoutReadingWholeChats() = runTest {
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)
		for (number in 1..30) {
			store.append(bob, message("$number"))
			store.append(carol, message("carol $number"))
		}
		vault.reads.clear()

		val last = store.lastMessages()

		assertEquals(mapOf(bob to message("30"), carol to message("carol 30")), last)
		assertEquals(3, vault.reads.size, "one read for the index and one for each chat")
	}

	// ---- step C16d, part 4a: unread messages

	private suspend fun HistoryStore.unread(contact: String): Int = unreadCounts()[contact] ?: 0

	@Test
	fun onlyReceivedMessagesCanBeUnread() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, message("hi Alice"))
		store.append(bob, message("hi Bob", fromMe = true))
		store.append(bob, message(null)) // it couldn't be read, but the user should still see that it came
		store.append(carol, message("hi Carol", fromMe = true))

		assertEquals(2, store.unread(bob))
		assertEquals(0, store.unread(carol))
	}

	@Test
	fun markingAsReadChangesOnlyThisChat() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, message("from Bob"))
		store.append(carol, message("from Carol"))

		store.markAsRead(bob)

		assertEquals(0, store.unread(bob))
		assertEquals(1, store.unread(carol))
		assertEquals(listOf<String?>("from Bob"), store.texts(bob))
	}

	@Test
	fun aNewMessageDoesNotMakeTheOldOnesUnreadAgain() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, message("one"))
		store.append(bob, message("two"))
		store.markAsRead(bob)

		store.append(bob, message("three"))

		assertEquals(1, store.unread(bob))
	}

	@Test
	fun whatWasReadIsStillReadAfterARestart() = runTest {
		val disk = FakeDisk()
		val store = HistoryStore(disk.openVault())
		store.append(bob, message("one"))
		store.markAsRead(bob)
		store.append(bob, message("two"))

		assertEquals(1, HistoryStore(disk.openVault()).unread(bob))
	}

	@Test
	fun aRemovedMessageDoesNotDisturbTheCount() = runTest {
		val store = HistoryStore(FakeDisk().openVault())
		store.append(bob, message("one"))
		store.append(bob, waiting("two"))
		store.append(bob, message("three"))

		store.remove(bob, "id of two")

		assertEquals(2, store.unread(bob))
	}

	@Test
	fun markingAnUnknownChatAsReadLeavesNothingBehind() = runTest {
		// for example, the user opens a new chat and writes nothing
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)

		store.markAsRead(bob)

		assertEquals(emptyList(), vault.writes)
		assertEquals(0, store.unread(bob))
	}

	@Test
	fun countingReadsOnlyTheUnreadMessages() = runTest {
		val vault = RecordingVault(FakeDisk().openVault())
		val store = HistoryStore(vault)
		for (number in 1..30) store.append(bob, message("$number"))
		store.markAsRead(bob)
		store.append(bob, message("31"))
		store.append(bob, message("32"))
		vault.reads.clear()

		assertEquals(2, store.unread(bob))

		assertEquals(3, vault.reads.size, "one read for the index and one for each unread message")
	}
}
