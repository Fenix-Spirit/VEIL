import com.spiritfenix.veil.client.chat.Chat
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * Step C16d, part 3c: a list of chats that updates by itself.
 * The test with a real server is in LiveChatTest (integration-tests).
 */
class VeilClientWatchChatsTest {
	private val bob = "bob@server"
	private val carol = "carol@server"
	private val disk = FakeDisk()

	private val engine = MockEngine { request ->
		if (request.url.encodedPath == "/v1/auth/register") accountCreated() else respond("", HttpStatusCode.NotFound)
	}

	private suspend fun newClient() = VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun saveMessageFrom(contact: String, time: Long) = HistoryStore(disk.openVault())
		.append(contact, StoredMessage("from $contact", fromMe = false, timestampMillis = time, text = "hi Alice"))

	@Test
	fun theFirstListIsWhatIsAlreadySaved() = runTest(timeout = 10.seconds) {
		saveMessageFrom(bob, time = 1_000)
		saveMessageFrom(carol, time = 2_000)

		assertEquals(listOf(carol, bob), newClient().watchChats().first().map { it.contact })
	}

	@Test
	fun theListFollowsAMessageAndIsNeverRepeated() = runTest(timeout = 10.seconds) {
		saveMessageFrom(carol, time = 1_000)
		val client = newClient()
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		val screen = Channel<List<Chat>>(Channel.UNLIMITED)
		backgroundScope.launch { client.watchChats().collect { screen.send(it) } }
		assertEquals(listOf(carol to MessageState.RECEIVED), screen.nextChats())

		// there is no connection, so the message waits
		val sending = launch { client.send(bob, "hi Bob") }
		assertEquals(listOf(bob to MessageState.WAITING, carol to MessageState.RECEIVED), screen.nextChats())

		sending.cancelAndJoin()
		assertEquals(listOf(bob to MessageState.NOT_SENT, carol to MessageState.RECEIVED), screen.nextChats())
	}

	private suspend fun Channel<List<Chat>>.nextChats(): List<Pair<String, MessageState>> =
		receive().map { it.contact to it.lastMessage.state }

	@Test
	fun theBadgeDisappearsWhenTheChatIsRead() = runTest(timeout = 10.seconds) {
		saveMessageFrom(bob, time = 1_000)
		val client = newClient()
		val screen = Channel<List<Chat>>(Channel.UNLIMITED)
		backgroundScope.launch { client.watchChats().collect { screen.send(it) } }
		assertEquals(1, screen.receive().single().unread)

		client.markAsRead(bob)

		assertEquals(0, screen.receive().single().unread)
	}
}
