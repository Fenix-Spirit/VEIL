import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.spiritfenix.veil.client.auth.AuthError
import com.spiritfenix.veil.client.auth.AuthState
import com.spiritfenix.veil.ui.auth.AuthContent
import kotlin.test.*

// Fields are found in the order username, password, repeat. Everything else is found by test tag:
// "submit", "switch" (to the other mode), "age" (the checkbox) and "error".
@OptIn(ExperimentalTestApi::class)
class AuthContentTest {
	private val textField = hasSetTextAction()

	private data class Sent(val username: String, val password: String, val repeated: String, val age: Boolean)

	private var sent: Sent? = null
	private var switches = 0

	private fun ComposeUiTest.show(state: AuthState) = setContent {
		AuthContent(
			state,
			onSubmit = { username, password, repeated, age -> sent = Sent(username, password, repeated, age) },
			onSwitchMode = { switches++ },
		)
	}

	@Test
	fun registeringAsksForThePasswordTwiceAndTheAge() = runComposeUiTest {
		show(AuthState.Form(registering = true))

		onAllNodes(textField).assertCountEquals(3)
		onNodeWithTag("age").assertExists()
	}

	@Test
	fun loggingInAsksForNeither() = runComposeUiTest {
		show(AuthState.Form(registering = false))

		onAllNodes(textField).assertCountEquals(2)
		onNodeWithTag("age").assertDoesNotExist()
	}

	@Test
	fun registerSendsEverythingThatWasEntered() = runComposeUiTest {
		show(AuthState.Form(registering = true))

		onAllNodes(textField)[0].performTextInput("alice")
		onAllNodes(textField)[1].performTextInput("first one")
		onAllNodes(textField)[2].performTextInput("second one")
		onNodeWithTag("age").performClick()
		onNodeWithTag("submit").performClick()

		runOnIdle { assertEquals(Sent("alice", "first one", "second one", true), sent) }
	}

	@Test
	fun loginSendsOnlyNameAndPassword() = runComposeUiTest {
		show(AuthState.Form(registering = false))

		onAllNodes(textField)[0].performTextInput("alice")
		onAllNodes(textField)[1].performTextInput("secret")
		onNodeWithTag("submit").performClick()

		runOnIdle { assertEquals(Sent("alice", "secret", "", false), sent) }
	}

	@Test
	fun theOtherModeCanBeChosen() = runComposeUiTest {
		show(AuthState.Form(registering = true))

		onNodeWithTag("switch").performClick()

		runOnIdle { assertEquals(1, switches) }
	}

	@Test
	fun nothingCanBePressedWhileWorking() = runComposeUiTest {
		show(AuthState.Form(registering = true, working = true))

		onNodeWithTag("submit").assertIsNotEnabled()
		onNodeWithTag("switch").assertIsNotEnabled()
	}

	@Test
	fun anErrorIsShown() = runComposeUiTest {
		show(AuthState.Form(registering = false, error = AuthError.WrongCredentials))

		onNodeWithTag("error").assertExists()
	}

	@Test
	fun withoutAnErrorNoneIsShown() = runComposeUiTest {
		show(AuthState.Form(registering = false))

		onNodeWithTag("error").assertDoesNotExist()
	}

	// ---- only what is wrong turns red

	private val red = SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)
	private val hidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)

	/** Shows a form with [error] and checks, field by field from the top, which ones are red. */
	private fun ComposeUiTest.assertRed(error: AuthError, vararg expected: Boolean, registering: Boolean = true) {
		show(AuthState.Form(registering = registering, error = error))
		expected.forEachIndexed { index, isRed ->
			onAllNodes(textField)[index].assert(if (isRed) red else !red)
		}
	}

	@Test
	fun aBadNameMarksOnlyTheName() = runComposeUiTest {
		assertRed(AuthError.InvalidUsername, true, false, false)
	}

	@Test
	fun aTakenNameMarksOnlyTheName() = runComposeUiTest {
		assertRed(AuthError.UsernameTaken, true, false, false)
	}

	@Test
	fun aShortPasswordMarksOnlyThePassword() = runComposeUiTest {
		assertRed(AuthError.PasswordTooShort, false, true, false)
	}

	@Test
	fun differentPasswordsMarkOnlyTheRepeat() = runComposeUiTest {
		assertRed(AuthError.PasswordsDiffer, false, false, true)
	}

	// the server doesn't say which of the two was wrong
	@Test
	fun wrongCredentialsMarkNameAndPassword() = runComposeUiTest {
		assertRed(AuthError.WrongCredentials, true, true, registering = false)
	}

	@Test
	fun aServerErrorMarksNoField() = runComposeUiTest {
		assertRed(AuthError.ServerUnreachable, false, false, false)
	}

	@Test
	fun onlyThePasswordsAreHidden() = runComposeUiTest {
		show(AuthState.Form(registering = true))

		onAllNodes(textField)[0].assert(!hidden)
		onAllNodes(textField)[1].assert(hidden)
		onAllNodes(textField)[2].assert(hidden)
	}

	@Test
	fun theNameStaysWhenSwitchingModes() = runComposeUiTest {
		var state by mutableStateOf<AuthState>(AuthState.Form(registering = true))
		setContent { AuthContent(state, onSubmit = { _, _, _, _ -> }, onSwitchMode = {}) }
		onAllNodes(textField)[0].performTextInput("alice")

		runOnIdle { state = AuthState.Form(registering = false) }

		onAllNodes(textField)[0].assertTextContains("alice")
	}

	@Test
	fun thereIsNothingToFillInWhileLoading() = runComposeUiTest {
		show(AuthState.Loading)

		onAllNodes(textField).assertCountEquals(0)
	}
}
