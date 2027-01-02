import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.spiritfenix.veil.ui.home.HomeContent
import com.spiritfenix.veil.ui.theme.VeilTheme
import kotlin.test.*

// The "pick a chat" placeholder in the wide layout has the test tag "nothing-selected".
@OptIn(ExperimentalTestApi::class)
class HomeContentTest {
	private val wide = 900
	private val narrow = 400

	private fun ComposeUiTest.show(width: Int, selected: () -> String?) = setContent {
		VeilTheme {
			HomeContent(
				selected = selected(),
				list = { Text("the chat list") },
				conversation = { contact ->
					// remembers who it was created for, as a text field remembers a draft
					val createdFor = remember { contact }
					Text("talking to $contact, created for $createdFor")
				},
				modifier = Modifier.requiredSize(width.dp, 600.dp),
			)
		}
	}

	@Test
	fun wideWithNothingSelectedShowsTheListAndAHint() = runComposeUiTest {
		show(wide) { null }

		onNodeWithText("the chat list").assertExists()
		onNodeWithTag("nothing-selected").assertExists()
	}

	@Test
	fun wideShowsTheListAndTheConversationTogether() = runComposeUiTest {
		show(wide) { "bob@server" }

		onNodeWithText("the chat list").assertExists()
		onNodeWithText("talking to bob@server", substring = true).assertExists()
		onNodeWithTag("nothing-selected").assertDoesNotExist()
	}

	@Test
	fun narrowWithNothingSelectedShowsOnlyTheList() = runComposeUiTest {
		show(narrow) { null }

		onNodeWithText("the chat list").assertExists()
		onNodeWithTag("nothing-selected").assertDoesNotExist()
	}

	@Test
	fun narrowShowsOnlyTheConversation() = runComposeUiTest {
		show(narrow) { "bob@server" }

		onNodeWithText("talking to bob@server", substring = true).assertExists()
		onNodeWithText("the chat list").assertDoesNotExist()
	}

	// otherwise what you typed to bob would still be in the field when you open carol
	@Test
	fun anotherContactGetsAFreshConversation() = runComposeUiTest {
		var selected by mutableStateOf("bob@server")
		show(wide) { selected }

		runOnIdle { selected = "carol@server" }

		onNodeWithText("talking to carol@server, created for carol@server").assertExists()
	}
}
