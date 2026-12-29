import com.spiritfenix.veil.client.chat.Chat
import com.spiritfenix.veil.client.chat.ChatMessage
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.SendResult
import com.spiritfenix.veil.client.VeilClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals

/** Step C16d, parts 3b and 3c: a chat and a list of chats that update by themselves, with the real server. */
class LiveChatTest {

	/** An open chat. Every list that the screen would draw goes to the returned channel. */
	private fun CoroutineScope.openChat(client: VeilClient, handle: String): Channel<List<ChatMessage>> {
		val screen = Channel<List<ChatMessage>>(Channel.UNLIMITED)
		launch { client.watchMessages(handle, limit = 50).collect { screen.send(it) } }
		return screen
	}

	private suspend fun Channel<List<ChatMessage>>.nextStates(): List<MessageState> = receive().map { it.state }

	@Test
	fun bothScreensUpdateByThemselves() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		goOnline(bob)
		val alicesScreen = openChat(alice, "bob@server")
		val bobsScreen = openChat(bob, "alice@server")
		assertEquals(emptyList(), alicesScreen.receive())
		assertEquals(emptyList(), bobsScreen.receive())

		alice.send("bob@server", "hello Bob")

		assertEquals(listOf(MessageState.WAITING), alicesScreen.nextStates())
		assertEquals(listOf(MessageState.SENT), alicesScreen.nextStates())
		val received = bobsScreen.receive().single()
		assertEquals<MessageContent>(MessageContent.Text("hello Bob"), received.content)
		assertEquals(MessageState.RECEIVED, received.state)
	}

	@Test
	fun aMessageToAnUnknownContactDisappearsAgain() = endToEnd { server ->
		val alice = server.newUser("alice")
		goOnline(alice)
		val screen = openChat(alice, "nobody@server")
		assertEquals(emptyList(), screen.receive())

		assertEquals<SendResult>(SendResult.UnknownContact, alice.send("nobody@server", "hello?"))

		assertEquals(listOf(MessageState.WAITING), screen.nextStates())
		assertEquals(emptyList(), screen.nextStates())
	}

	@Test
	fun theNewestChatMovesToTheTop() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		val carol = server.newUser("carol")
		goOnline(alice)
		goOnline(bob)
		goOnline(carol)
		val screen = Channel<List<Chat>>(Channel.UNLIMITED)
		launch { alice.watchChats().collect { screen.send(it) } }
		suspend fun nextChats() = screen.receive().map { it.contact to it.lastMessage.state }
		assertEquals(emptyList(), nextChats())

		carol.send("alice@server", "hello Alice")
		assertEquals(listOf("carol@server" to MessageState.RECEIVED), nextChats())

		alice.send("bob@server", "hello Bob")
		assertEquals(
			listOf("bob@server" to MessageState.WAITING, "carol@server" to MessageState.RECEIVED),
			nextChats(),
		)
		assertEquals(
			listOf("bob@server" to MessageState.SENT, "carol@server" to MessageState.RECEIVED),
			nextChats(),
		)

		carol.send("alice@server", "are you there?")
		assertEquals(
			listOf("carol@server" to MessageState.RECEIVED, "bob@server" to MessageState.SENT),
			nextChats(),
		)
	}
}
