import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.spiritfenix.veil.client.chat.NewChat
import com.spiritfenix.veil.ui.chats.NewChatDialog
import com.spiritfenix.veil.ui.theme.VeilTheme
import kotlin.test.*

// Test tags: "start" and "cancel" on the two buttons, "error" on the error text.
@OptIn(ExperimentalTestApi::class)
class NewChatDialogTest {
	private var started: String? = null
	private var dismissed = false

	private fun ComposeUiTest.show(error: NewChat? = null) = setContent {
		VeilTheme { NewChatDialog(error, onStart = { started = it }, onDismiss = { dismissed = true }) }
	}

	@Test
	fun startSendsTheTypedName() = runComposeUiTest {
		show()

		onNode(hasSetTextAction()).performTextInput("bob")
		onNodeWithTag("start").performClick()

		runOnIdle { assertEquals("bob", started) }
	}

	@Test
	fun cancelClosesWithoutStarting() = runComposeUiTest {
		show()

		onNodeWithTag("cancel").performClick()

		runOnIdle {
			assertTrue(dismissed)
			assertNull(started)
		}
	}

	@Test
	fun withoutAnErrorNoneIsShown() = runComposeUiTest {
		show()

		onNodeWithTag("error", useUnmergedTree = true).assertDoesNotExist()
	}

	@Test
	fun aBadNameIsExplained() = runComposeUiTest {
		show(NewChat.InvalidUsername)

		onNodeWithTag("error", useUnmergedTree = true).assertExists()
	}

	@Test
	fun yourOwnNameIsExplained() = runComposeUiTest {
		show(NewChat.Yourself)

		onNodeWithTag("error", useUnmergedTree = true).assertExists()
	}
}
