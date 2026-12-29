import com.spiritfenix.veil.client.Login
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.SendResult
import com.spiritfenix.veil.client.VeilClient
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Step C16d, part 1: the message history, with two real clients and the real server. */
class HistoryTest {

	/** The chat as pairs of text and state, oldest first. */
	private suspend fun VeilClient.chatWith(handle: String): List<Pair<String, MessageState>> =
		messages(handle, limit = 50).map { assertIs<MessageContent.Text>(it.content).text to it.state }

	@Test
	fun bothPeopleSeeTheSameChatAfterARestart() = endToEnd { server ->
		val alicesDisk = MemoryDisk()
		val bobsDisk = MemoryDisk()
		val alice = server.newUser("alice", alicesDisk)
		val bob = server.newUser("bob", bobsDisk)
		val aliceInbox = goOnline(alice)
		val bobInbox = goOnline(bob)
		alice.send("bob@server", "hello Bob")
		assertEquals("hello Bob", bobInbox.nextText())
		bob.send("alice@server", "hello Alice")
		assertEquals("hello Alice", aliceInbox.nextText())

		// both open the app again, and nobody has logged in yet
		assertEquals(
			listOf("hello Bob" to MessageState.SENT, "hello Alice" to MessageState.RECEIVED),
			server.startApp(alicesDisk).chatWith("bob@server"),
		)
		assertEquals(
			listOf("hello Bob" to MessageState.RECEIVED, "hello Alice" to MessageState.SENT),
			server.startApp(bobsDisk).chatWith("alice@server"),
		)
	}

	@Test
	fun aMessageWrittenOfflineCanBeSentAfterARestart() = endToEnd { server ->
		val alicesDisk = MemoryDisk()
		val alice = server.newUser("alice", alicesDisk)
		val bob = server.newUser("bob")
		val bobInbox = goOnline(bob)

		// Alice has no connection. She writes to Bob and closes the app.
		val sending = launch { alice.send("bob@server", "hello Bob") }
		while (alice.messages("bob@server", limit = 50).isEmpty()) delay(10)
		sending.cancelAndJoin()

		// Later she opens it again, with a connection. Nothing leaves by itself.
		val aliceAgain = server.startApp(alicesDisk)
		assertEquals<Login>(Login.LoggedIn("alice@server"), aliceAgain.login("alice", PASSWORD))
		goOnline(aliceAgain)
		delay(200)
		assertEquals(listOf("hello Bob" to MessageState.NOT_SENT), aliceAgain.chatWith("bob@server"))
		assertEquals(0, server.queue.everStored.size, "only Alice decides that it is sent")

		// She clicks "try again".
		val id = aliceAgain.messages("bob@server", limit = 50).single().id
		assertEquals<SendResult>(SendResult.Sent, aliceAgain.sendAgain("bob@server", id))

		assertEquals("hello Bob", bobInbox.nextText())
		assertEquals(listOf("hello Bob" to MessageState.SENT), aliceAgain.chatWith("bob@server"))
		assertEquals(1, server.queue.everStored.size)
	}
}
