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
import kotlin.test.assertFalse
import kotlin.test.fail
import kotlin.time.Duration.Companion.milliseconds

/** Step C16d, part 1: the app reads the messages of a chat. */
@OptIn(ExperimentalCoroutinesApi::class)
class VeilClientMessagesTest {
	private val bob = "bob@server"
	private val disk = FakeDisk()
	private val paths = mutableListOf<String>()

	private val engine = MockEngine { request ->
		paths += request.url.encodedPath
		if (request.url.encodedPath == "/v1/auth/register") accountCreated() else respond("", HttpStatusCode.NotFound)
	}

	private suspend fun newClient() = VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun save(vararg messages: StoredMessage) {
		val history = HistoryStore(disk.openVault())
		for (message in messages) history.append(bob, message)
	}

	private val received = StoredMessage("1", fromMe = false, timestampMillis = 1_000, text = "hi Alice")
	private val confirmed = StoredMessage("2", fromMe = true, timestampMillis = 2_000, text = "hi Bob")
	private val unconfirmed = StoredMessage("3", fromMe = true, timestampMillis = 3_000, text = "lunch?", sent = false)

	@Test
	fun everyMessageSaysWhatHappenedToIt() = runTest {
		save(received, confirmed, unconfirmed)

		assertEquals(
			listOf(
				ChatMessage("1", 1_000, MessageContent.Text("hi Alice"), MessageState.RECEIVED),
				ChatMessage("2", 2_000, MessageContent.Text("hi Bob"), MessageState.SENT),
				ChatMessage("3", 3_000, MessageContent.Text("lunch?"), MessageState.NOT_SENT),
			),
			newClient().messages(bob, limit = 50),
		)
	}

	@Test
	fun aMessageThatCouldNotBeReadIsShownAsUnreadable() = runTest {
		save(received.copy(text = null))

		assertEquals<MessageContent>(MessageContent.Unreadable, newClient().messages(bob, limit = 50).single().content)
	}

	@Test
	fun aMessageIsWaitingOnlyWhileAnAttemptRuns() = runTest {
		val client = newClient()
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		val sending = launch { client.send(bob, "hi Bob") }
		runCurrent()

		assertEquals(MessageState.WAITING, client.firstMessage().state)

		sending.cancelAndJoin()
		assertEquals(MessageState.NOT_SENT, client.firstMessage().state)
	}

	/** Waits in real time until there is one, because the browser encrypts outside of the fake clock. */
	private suspend fun VeilClient.firstMessage(): ChatMessage {
		repeat(500) {
			messages(bob, limit = 50).firstOrNull()?.let { return it }
			withContext(Dispatchers.Default) { delay(10.milliseconds) }
		}
		fail("the chat with $bob is still empty")
	}

	@Test
	fun theLimitKeepsTheNewestMessages() = runTest {
		save(received, confirmed, unconfirmed)

		assertEquals(listOf("2", "3"), newClient().messages(bob, limit = 2).map { it.id })
	}

	@Test
	fun capitalLettersAreTheSameChat() = runTest {
		save(received)

		assertEquals("1", newClient().messages("Bob@Server", limit = 50).single().id)
	}

	@Test
	fun aChatWithoutMessagesIsEmpty() = runTest {
		assertEquals(emptyList(), newClient().messages(bob, limit = 50))
	}

	@Test
	fun oldMessagesCanBeReadWithoutTheServer() = runTest {
		// the app was just opened, without internet: nobody is logged in
		save(received)

		assertEquals(1, newClient().messages(bob, limit = 50).size)

		assertEquals(emptyList(), paths)
	}

	@Test
	fun printingAMessageDoesNotShowItsText() = runTest {
		save(received)

		assertFalse("hi Alice" in newClient().messages(bob, limit = 50).toString())
	}
}
