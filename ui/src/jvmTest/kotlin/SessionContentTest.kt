import androidx.compose.material3.Text
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.spiritfenix.veil.ui.session.SessionContent
import com.spiritfenix.veil.ui.session.SessionState
import com.spiritfenix.veil.ui.session.sessionState
import kotlin.test.*

class SessionContentTest {
	// the test supplies its own two "screens", so it can tell which one was chosen
	private fun ComposeUiTest.show(state: SessionState) = setContent {
		SessionContent(
			state,
			loggedOut = { Text("account screen") },
			loggedIn = { handle -> Text("chats of $handle") },
		)
	}

	@Test
	fun noHandleMeansLoggedOut() {
		assertEquals(SessionState.LoggedOut, sessionState(null))
	}

	@Test
	fun aHandleMeansLoggedIn() {
		assertEquals(SessionState.LoggedIn("alice@server"), sessionState("alice@server"))
	}

	@Test
	fun whileLoadingNeitherScreenShows() = runComposeUiTest {
		show(SessionState.Loading)

		onNodeWithText("account screen").assertDoesNotExist()
		onNodeWithText("chats of", substring = true).assertDoesNotExist()
	}

	@Test
	fun loggedOutShowsTheAccountScreen() = runComposeUiTest {
		show(SessionState.LoggedOut)

		onNodeWithText("account screen").assertIsDisplayed()
	}

	@Test
	fun loggedInShowsTheChatsOfThatHandle() = runComposeUiTest {
		show(SessionState.LoggedIn("alice@server"))

		onNodeWithText("chats of alice@server").assertIsDisplayed()
		onNodeWithText("account screen").assertDoesNotExist()
	}
}
