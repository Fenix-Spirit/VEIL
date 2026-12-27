import com.spiritfenix.veil.client.ChatMessage
import com.spiritfenix.veil.client.MessageContent
import com.spiritfenix.veil.client.MessageState
import com.spiritfenix.veil.client.SendResult
import com.spiritfenix.veil.client.VeilClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals

/** Step C16d, part 3b: a chat that updates by itself, with real clients and the real server. */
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
}
