import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import com.spiritfenix.veil.client.chat.ChatMessage
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.conversation.ConversationState
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.conversation.SendProblem
import com.spiritfenix.veil.ui.conversation.ConversationContent
import com.spiritfenix.veil.ui.theme.VeilTheme
import kotlin.test.*

// Test tags: "message" on each bubble, "retry", "send", "back", "problem", "dismiss" and "offline".
@OptIn(ExperimentalTestApi::class)
class ConversationContentTest {
	private var sent: String? = null
	private var retried: String? = null
	private var dismissed = false
	private var wentBack = false

	private val field = hasSetTextAction()
	private val empty = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))

	private fun message(id: String, text: String, state: MessageState) =
		ChatMessage(id, timestampMillis = 1_000, MessageContent.Text(text), state)

	private val hello = message("1", "hello there", MessageState.RECEIVED)
	private val reply = message("2", "good to see you", MessageState.SENT)
	private val failed = message("3", "this one failed", MessageState.NOT_SENT)

	private fun ready(
		vararg messages: ChatMessage,
		problem: SendProblem? = null,
		returnedText: String? = null,
		online: Boolean = true,
	) = ConversationState.Ready(messages.toList(), problem, returnedText, online)

	private fun ComposeUiTest.show(state: ConversationState) = setContent {
		VeilTheme {
			ConversationContent(
				contact = "bob@server",
				state = state,
				onSend = { sent = it },
				onRetry = { retried = it },
				onProblemShown = { dismissed = true },
				onBack = { wentBack = true },
			)
		}
	}

	@Test
	fun theContactAndEveryMessageAreShown() = runComposeUiTest {
		show(ready(hello, reply))

		onNodeWithText("bob", substring = true).assertExists()
		onAllNodesWithTag("message").assertCountEquals(2)
		onNodeWithText("hello there", substring = true).assertExists()
		onNodeWithText("good to see you", substring = true).assertExists()
	}

	@Test
	fun sendingPassesTheTextOnAndEmptiesTheField() = runComposeUiTest {
		show(ready())

		onNode(field).performTextInput("a new message")
		onNodeWithTag("send").performClick()

		runOnIdle { assertEquals("a new message", sent) }
		onNode(field).assert(empty)
	}

	@Test
	fun onlyAMessageThatWasNotSentCanBeRetried() = runComposeUiTest {
		show(ready(hello, reply, failed))

		onAllNodesWithTag("retry", useUnmergedTree = true).assertCountEquals(1)
		onNodeWithTag("retry", useUnmergedTree = true).performClick()

		runOnIdle { assertEquals("3", retried) }
	}

	@Test
	fun aProblemIsShownAndCanBeDismissed() = runComposeUiTest {
		show(ready(problem = SendProblem.UnknownContact))

		onNodeWithTag("problem").assertExists()
		onNodeWithTag("dismiss").performClick()

		runOnIdle { assertTrue(dismissed) }
	}

	@Test
	fun withoutAProblemNoneIsShown() = runComposeUiTest {
		show(ready(hello))

		onNodeWithTag("problem").assertDoesNotExist()
		onNodeWithTag("offline").assertDoesNotExist()
	}

	@Test
	fun aReturnedTextGoesBackIntoTheField() = runComposeUiTest {
		show(ready(problem = SendProblem.UnknownContact, returnedText = "hi Bob"))

		onNode(field).assertTextContains("hi Bob")
	}

	@Test
	fun beingOfflineIsShown() = runComposeUiTest {
		show(ready(hello, online = false))

		onNodeWithTag("offline").assertExists()
	}

	@Test
	fun theBackButtonGoesBack() = runComposeUiTest {
		show(ready(hello))

		onNodeWithTag("back").performClick()

		runOnIdle { assertTrue(wentBack) }
	}

	@Test
	fun whileLoadingThereAreNoMessages() = runComposeUiTest {
		show(ConversationState.Loading)

		onAllNodesWithTag("message").assertCountEquals(0)
	}
}
