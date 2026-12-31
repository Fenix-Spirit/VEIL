import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.spiritfenix.veil.client.unlock.UnlockState
import com.spiritfenix.veil.ui.unlock.UnlockContent
import kotlin.test.*

// The tests find things by what they can do, not by their text, so they pass in every language.
@OptIn(ExperimentalTestApi::class)
class UnlockContentTest {
	private val textField = hasSetTextAction()
	// by role: a disabled text field also is "clickable but not typeable"
	private val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

	@Test
	fun creatingAsksForThePassphraseTwice() = runComposeUiTest {
		setContent { UnlockContent(UnlockState.Form(creating = true)) { _, _ -> } }

		onAllNodes(textField).assertCountEquals(2)
	}

	@Test
	fun unlockingAsksForItOnce() = runComposeUiTest {
		setContent { UnlockContent(UnlockState.Form(creating = false)) { _, _ -> } }

		onAllNodes(textField).assertCountEquals(1)
	}

	@Test
	fun theButtonSendsBothPassphrasesWhenCreating() = runComposeUiTest {
		var sent: Pair<String, String>? = null
		setContent { UnlockContent(UnlockState.Form(creating = true)) { a, b -> sent = a to b } }

		onAllNodes(textField)[0].performTextInput("first one")
		onAllNodes(textField)[1].performTextInput("second one")
		onNode(button).performClick()

		runOnIdle { assertEquals("first one" to "second one", sent) }
	}

	@Test
	fun theButtonSendsOnlyOnePassphraseWhenUnlocking() = runComposeUiTest {
		var sent: Pair<String, String>? = null
		setContent { UnlockContent(UnlockState.Form(creating = false)) { a, b -> sent = a to b } }

		onNode(textField).performTextInput("the only one")
		onNode(button).performClick()

		runOnIdle { assertEquals("the only one" to "", sent) }
	}

	@Test
	fun theButtonCannotBePressedWhileWorking() = runComposeUiTest {
		setContent { UnlockContent(UnlockState.Form(creating = false, working = true)) { _, _ -> } }

		onNode(button).assertIsNotEnabled()
	}
}
