import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.StoredMessage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/**
 * Step C16d, part 3a: the history says when something in it changed.
 * The number means nothing by itself. A new number only says "read again".
 */
class HistoryChangesTest {
	private val bob = "bob@server"
	private val disk = FakeDisk()

	private fun message(id: String) =
		StoredMessage(id, fromMe = true, timestampMillis = 1_000, text = "text $id", sent = false)

	@Test
	fun everyNewMessageIsAChange() = runTest {
		val store = HistoryStore(disk.openVault())
		val atTheStart = store.changes.value

		store.append(bob, message("1"))
		val afterOne = store.changes.value
		store.append(bob, message("2"))
		val afterTwo = store.changes.value

		assertEquals(3, setOf(atTheStart, afterOne, afterTwo).size, "every change needs a number of its own")
	}

	@Test
	fun aRepeatedMessageIsNotAChange() = runTest {
		val store = HistoryStore(disk.openVault())
		store.append(bob, message("1"))
		val before = store.changes.value

		store.append(bob, message("1"))

		assertEquals(before, store.changes.value)
	}

	@Test
	fun aMessageWithANewStateIsAChange() = runTest {
		val store = HistoryStore(disk.openVault())
		store.append(bob, message("1"))
		val before = store.changes.value

		store.update(bob, "1") { it.copy(sent = true) }

		assertNotEquals(before, store.changes.value)
	}

	@Test
	fun aRemovedMessageIsAChange() = runTest {
		val store = HistoryStore(disk.openVault())
		store.append(bob, message("1"))
		store.append(bob, message("2"))

		val withTwo = store.changes.value
		store.remove(bob, "2") // the chat still has a message
		val withOne = store.changes.value
		assertNotEquals(withTwo, withOne)

		store.remove(bob, "1") // the chat is empty now
		assertNotEquals(withOne, store.changes.value)
	}

	@Test
	fun removingAMessageThatIsNotThereIsNotAChange() = runTest {
		val store = HistoryStore(disk.openVault())
		store.append(bob, message("1"))
		val before = store.changes.value

		store.remove(bob, "another id")

		assertEquals(before, store.changes.value)
	}

	@Test
	fun aRemovalThatFailsHalfwayIsStillAChange() = runTest {
		HistoryStore(disk.openVault()).append(bob, message("1"))
		// destroying the message works, but the index can't be written
		val store = HistoryStore(CrashingVault(disk.openVault(), allowedPuts = 0))
		val before = store.changes.value

		assertFailsWith<IllegalStateException> { store.remove(bob, "1") }

		assertEquals(emptyList(), store.latest(bob, 50))
		assertNotEquals(before, store.changes.value, "the message is gone, so the screen must read again")
	}

	@Test
	fun readingIsNotAChange() = runTest {
		// if it were, the screen would read, which is a change, so it would read again, forever
		val store = HistoryStore(disk.openVault())
		store.append(bob, message("1"))
		val before = store.changes.value

		store.latest(bob, 50)
		store.find(bob, "1")
		store.lastMessages()

		assertEquals(before, store.changes.value)
	}

	@Test
	fun markingAsReadIsAChangeOnlyTheFirstTime() = runTest {
		// the app will call this very often, for every list it draws
		val store = HistoryStore(disk.openVault())
		store.append(bob, message("1").copy(fromMe = false))
		val unread = store.changes.value

		store.markAsRead(bob)
		val read = store.changes.value
		assertNotEquals(unread, read)

		store.markAsRead(bob)
		assertEquals(read, store.changes.value, "nothing was unread any more")
	}
}
