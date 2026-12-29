import com.spiritfenix.veil.client.chat.ChatMessage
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
 * Step C16d, part 3b: a chat that updates by itself.
 * The tests with a real server are in LiveChatTest (integration-tests).
 */
class VeilClientWatchMessagesTest {
	private val bob = "bob@server"
	private val disk = FakeDisk()

	private val engine = MockEngine { request ->
		if (request.url.encodedPath == "/v1/auth/register") accountCreated() else respond("", HttpStatusCode.NotFound)
	}

	private suspend fun newClient() = VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun saveTwoMessages() {
		val history = HistoryStore(disk.openVault())
		history.append(bob, StoredMessage("1", fromMe = false, timestampMillis = 1_000, text = "hi Alice"))
		history.append(bob, StoredMessage("2", fromMe = true, timestampMillis = 2_000, text = "hi Bob"))
	}

	@Test
	fun theFirstListIsWhatIsAlreadySaved() = runTest(timeout = 10.seconds) {
		saveTwoMessages()

		assertEquals(listOf("1", "2"), newClient().watchMessages(bob, limit = 50).first().map { it.id })
	}

	@Test
	fun theLimitAndTheCapitalLettersWorkLikeInMessages() = runTest(timeout = 10.seconds) {
		saveTwoMessages()

		assertEquals(listOf("2"), newClient().watchMessages("Bob@Server", limit = 1).first().map { it.id })
	}

	@Test
	fun theScreenFollowsAMessageAndGetsNoListTwice() = runTest(timeout = 10.seconds) {
		val client = newClient()
		client.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
		val screen = Channel<List<ChatMessage>>(Channel.UNLIMITED)
		backgroundScope.launch { client.watchMessages(bob, limit = 50).collect { screen.send(it) } }
		assertEquals(emptyList(), screen.receive(), "an empty chat is a list too, or the screen would wait forever")

		// there is no connection, so the message waits
		val sending = launch { client.send(bob, "hi Bob") }
		assertEquals(listOf(MessageState.WAITING), screen.receive().map { it.state })

		// this changes only the memory, and nothing on the disk
		sending.cancelAndJoin()
		assertEquals(listOf(MessageState.NOT_SENT), screen.receive().map { it.state })
	}
}
