import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.spiritfenix.veil.client.chat.Chat
import com.spiritfenix.veil.client.chat.ChatMessage
import com.spiritfenix.veil.client.chat.ChatsState
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.ui.chats.ChatsContent
import com.spiritfenix.veil.ui.theme.VeilTheme
import kotlin.test.*

// Test tags: "chat" on each row, "unread" on the Text with the number, "empty" and "offline".
@OptIn(ExperimentalTestApi::class)
class ChatsContentTest {
	private var opened: String? = null

	private fun chat(contact: String, text: String, unread: Int = 0) = Chat(
		contact,
		ChatMessage("id-$contact", timestampMillis = 1_000, MessageContent.Text(text), MessageState.RECEIVED),
		unread,
	)

	private val bob = chat("bob@server", "see you tomorrow")
	private val carol = chat("carol@server", "the photos are great")

	private var newChats = 0

	private var logouts = 0

	// inside the theme, as in the app: the rows read VeilTheme's colours and shapes
	private fun ComposeUiTest.show(state: ChatsState) = setContent {
		VeilTheme {
			ChatsContent(state, onOpenChat = { opened = it }, onNewChat = { newChats++ }, onLogout = { logouts++ })
		}
	}

	@Test
	fun theLogoutButtonLogsOut() = runComposeUiTest {
		show(ready(bob))

		onNodeWithTag("logout").performClick()

		runOnIdle { assertEquals(1, logouts) }
	}

	private fun ready(vararg chats: Chat, online: Boolean = true) = ChatsState.Ready(chats.toList(), online)

	@Test
	fun whileLoadingThereAreNoRowsAndNoEmptyMessage() = runComposeUiTest {
		show(ChatsState.Loading)

		onAllNodesWithTag("chat").assertCountEquals(0)
		onNodeWithTag("empty").assertDoesNotExist()
	}

	@Test
	fun anEmptyListSaysSo() = runComposeUiTest {
		show(ready())

		onNodeWithTag("empty").assertExists()
	}

	@Test
	fun everyChatIsARowWithItsNameAndLastMessage() = runComposeUiTest {
		show(ready(bob, carol))

		onAllNodesWithTag("chat").assertCountEquals(2)
		onNodeWithText("bob", substring = true).assertExists()
		onNodeWithText("see you tomorrow", substring = true).assertExists()
		onNodeWithTag("empty").assertDoesNotExist()
	}

	@Test
	fun pressingARowOpensThatChat() = runComposeUiTest {
		show(ready(bob, carol))

		onAllNodesWithTag("chat")[1].performClick()

		runOnIdle { assertEquals("carol@server", opened) }
	}

	// a clickable row merges what is inside it, so look at the unmerged tree
	@Test
	fun unreadMessagesAreCounted() = runComposeUiTest {
		show(ready(chat("bob@server", "hello", unread = 2)))

		onNodeWithTag("unread", useUnmergedTree = true).assertTextEquals("2")
	}

	@Test
	fun aReadChatHasNoCount() = runComposeUiTest {
		show(ready(bob))

		onNodeWithTag("unread", useUnmergedTree = true).assertDoesNotExist()
	}

	@Test
	fun theNewChatButtonAsksForANewChat() = runComposeUiTest {
		show(ready(bob))

		onNodeWithTag("newChat").performClick()

		runOnIdle { assertEquals(1, newChats) }
	}

	@Test
	fun beingOfflineIsShown() = runComposeUiTest {
		show(ready(bob, online = false))

		onNodeWithTag("offline").assertExists()
	}

	@Test
	fun beingOnlineShowsNoBanner() = runComposeUiTest {
		show(ready(bob, online = true))

		onNodeWithTag("offline").assertDoesNotExist()
	}
}
