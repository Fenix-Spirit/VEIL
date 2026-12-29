import com.spiritfenix.veil.client.chat.Chat
import com.spiritfenix.veil.client.chat.ChatMessage
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.fail
import kotlin.time.Duration.Companion.milliseconds

/** Step C16d, part 2b: the list of chats. */
@OptIn(ExperimentalCoroutinesApi::class)
class VeilClientChatsTest {
	private val bob = "bob@server"
	private val carol = "carol@server"
	private val disk = FakeDisk()
	private val paths = mutableListOf<String>()

	private val engine = MockEngine { request ->
		paths += request.url.encodedPath
		if (request.url.encodedPath == "/v1/auth/register") accountCreated() else respond("", HttpStatusCode.NotFound)
	}

	private suspend fun newClient() = VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun save(contact: String, message: StoredMessage) =
		HistoryStore(disk.openVault()).append(contact, message)

	private fun received(text: String, time: Long) =
		StoredMessage("id of $text", fromMe = false, timestampMillis = time, text = text)

	@Test
	fun aNewDeviceHasNoChats() = runTest {
		assertEquals(emptyList(), newClient().chats())
	}

	@Test
	fun everyChatShowsItsLastMessage() = runTest {
		save(bob, received("hi", time = 1_000))
		save(bob, StoredMessage("2", fromMe = true, timestampMillis = 2_000, text = "hello", sent = false))

		assertEquals(
			listOf(Chat(bob, ChatMessage("2", 2_000, MessageContent.Text("hello"), MessageState.NOT_SENT), unread = 1)),
			newClient().chats(),
		)
		assertEquals(emptyList(), paths, "the list must open without the server")
	}

	@Test
	fun theChatWithTheNewestMessageComesFirst() = runTest {
		save(bob, received("one", time = 1_000))
		save(carol, received("two", time = 2_000))
		assertEquals(listOf(carol, bob), newClient().chats().map { it.contact })

		save(bob, received("three", time = 3_000))
		assertEquals(listOf(bob, carol), newClient().chats().map { it.contact })
	}

	@Test
	fun anEmptyChatIsNotShown() = runTest {
		save(bob, StoredMessage("1", fromMe = true, timestampMillis = 1_000, text = "hi", sent = false))
		save(carol, received("hi Alice", time = 2_000))
		// a crash in the middle of removing the only message: Bob is still in the index
		val crashing = HistoryStore(CrashingVault(disk.openVault(), allowedPuts = 0))
		assertFailsWith<IllegalStateException> { crashing.remove(bob, "1") }

		assertEquals(listOf(carol), newClient().chats().map { it.contact })
	}

	@Test
	fun theLastMessageCanBeWaiting() = runTest {
		val client = newClient()
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		val sending = launch { client.send(bob, "hi Bob") }
		runCurrent()

		assertEquals(MessageState.WAITING, client.firstChat().lastMessage.state)

		sending.cancelAndJoin()
		assertEquals(MessageState.NOT_SENT, client.firstChat().lastMessage.state)
	}

	/** Waits in real time until there is one, because the browser encrypts outside of the fake clock. */
	private suspend fun VeilClient.firstChat(): Chat {
		repeat(500) {
			chats().firstOrNull()?.let { return it }
			withContext(Dispatchers.Default) { delay(10.milliseconds) }
		}
		fail("there is still no chat")
	}

	@Test
	fun printingTheListShowsNeitherContactsNorTexts() = runTest {
		save(bob, received("meet me at noon", time = 1_000).copy(id = "1"))

		val printed = newClient().chats().toString()

		assertFalse("bob" in printed)
		assertFalse("noon" in printed)
	}

	// ---- step C16d, part 4b: unread messages

	@Test
	fun everyChatSaysHowManyMessagesAreUnread() = runTest {
		save(bob, received("one", time = 1_000))
		save(bob, received("two", time = 2_000))
		save(carol, StoredMessage("1", fromMe = true, timestampMillis = 3_000, text = "hi Carol"))

		assertEquals(listOf(carol to 0, bob to 2), newClient().chats().map { it.contact to it.unread })
	}

	@Test
	fun aChatCanBeMarkedAsReadAndTheServerNeverKnows() = runTest {
		save(bob, received("hi", time = 1_000))
		save(carol, received("hello", time = 2_000))
		val client = newClient()

		client.markAsRead("Bob@Server")

		assertEquals(listOf(carol to 1, bob to 0), client.chats().map { it.contact to it.unread })
		assertEquals(emptyList(), paths, "when somebody reads a message is nobody else's business")
	}
}
