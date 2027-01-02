import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.auth.Account
import com.spiritfenix.veil.client.auth.AccountStore
import com.spiritfenix.veil.client.auth.AuthError
import com.spiritfenix.veil.client.auth.AuthState
import com.spiritfenix.veil.client.auth.AuthViewModel
import com.spiritfenix.veil.protocol.CURRENT_TERMS_VERSION
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.auth.RegisterRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
	@BeforeTest
	fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterTest
	fun resetMain() = Dispatchers.resetMain()

	private val disk = FakeDisk()

	// these tests never talk to the server
	private suspend fun viewModel() = AuthViewModel(
		VeilClient("https://veil.test", MockEngine { error("no request expected") }, disk.openVault())
	)

	private suspend fun AuthViewModel.loaded() = state.first { it != AuthState.Loading }

	@Test
	fun aDeviceWithoutAnAccountStartsOnRegister() = runTest {
		assertEquals(AuthState.Form(registering = true), viewModel().loaded())
	}

	@Test
	fun aDeviceWithAnAccountStartsOnLogin() = runTest {
		AccountStore(disk.openVault()).save(Account("alice@server", "d1"))

		assertEquals(AuthState.Form(registering = false), viewModel().loaded())
	}

	// ---- the register form is checked before anything is sent

	private suspend fun registerForm() = viewModel().also { it.loaded() }

	/** A form that is fine, except for what a test changes. */
	private fun AuthViewModel.tryRegister(
		username: String = "alice",
		password: String = "correct horse",
		repeated: String = password,
		ageConfirmed: Boolean = true,
	) = submit(username, password, repeated, ageConfirmed)

	private fun AuthViewModel.error() = assertIs<AuthState.Form>(state.value).error

	@Test
	fun aNameWithOtherCharactersIsRefused() = runTest {
		val viewModel = registerForm()
		viewModel.tryRegister(username = "ana maria")
		assertEquals(AuthError.InvalidUsername, viewModel.error())
	}

	@Test
	fun sevenCharactersAreTooShort() = runTest {
		val viewModel = registerForm()
		viewModel.tryRegister(password = "1234567")
		assertEquals(AuthError.PasswordTooShort, viewModel.error())
	}

	@Test
	fun differentPasswordsAreRefused() = runTest {
		val viewModel = registerForm()
		viewModel.tryRegister(repeated = "correct hose")
		assertEquals(AuthError.PasswordsDiffer, viewModel.error())
	}

	@Test
	fun theAgeMustBeConfirmed() = runTest {
		val viewModel = registerForm()
		viewModel.tryRegister(ageConfirmed = false)
		assertEquals(AuthError.AgeNotConfirmed, viewModel.error())
	}

	@Test
	fun switchingModeClearsTheError() = runTest {
		val viewModel = registerForm()
		viewModel.tryRegister(ageConfirmed = false)

		viewModel.switchMode()

		assertEquals(AuthState.Form(registering = false), viewModel.state.value)
	}

	// ---- talking to the server

	private suspend fun clientFor(engine: MockEngine) = VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun loadedViewModel(client: VeilClient) = AuthViewModel(client).also { it.loaded() }

	/** The form after the work of a submit has ended. */
	private suspend fun AuthViewModel.answer() =
		assertIs<AuthState.Form>(state.first { it is AuthState.Form && !it.working })

	@Test
	fun aValidRegistrationLogsIn() = runTest {
		var sent: RegisterRequest? = null
		val client = clientFor(MockEngine { request ->
			sent = ProtocolJson.decodeFromString(RegisterRequest.serializer(), request.body.toByteArray().decodeToString())
			accountCreated()
		})
		val viewModel = loadedViewModel(client)

		viewModel.tryRegister()

		assertNull(viewModel.answer().error)
		assertEquals("alice@server", client.watchLogin().first())
		assertEquals(CURRENT_TERMS_VERSION, sent?.termsVersion)
	}

	@Test
	fun aTakenUsernameIsShown() = runTest {
		val viewModel = loadedViewModel(clientFor(MockEngine { respond("", HttpStatusCode.Conflict) }))
		viewModel.tryRegister()
		assertEquals(AuthError.UsernameTaken, viewModel.answer().error)
	}

	@Test
	fun aServerThatCannotBeReachedIsShown() = runTest {
		val viewModel = loadedViewModel(clientFor(MockEngine { throw Error("no network") }))
		viewModel.tryRegister()
		assertEquals(AuthError.ServerUnreachable, viewModel.answer().error)
	}

	@Test
	fun aServerThatRefusesIsNotCalledUnreachable() = runTest {
		val viewModel = loadedViewModel(clientFor(MockEngine { respond("", HttpStatusCode.TooManyRequests) }))
		viewModel.tryRegister()
		assertEquals(AuthError.ServerRefused, viewModel.answer().error)
	}

	// the register rules don't apply to logging in: "abc" is sent and the server decides
	@Test
	fun aWrongPasswordIsShown() = runTest {
		val client = clientFor(MockEngine { request ->
			if (request.url.encodedPath == "/v1/auth/register") accountCreated()
			else respond("", HttpStatusCode.Unauthorized)
		})
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		val viewModel = loadedViewModel(client)

		viewModel.submit("alice", "abc", "", ageConfirmed = false)

		assertEquals(AuthError.WrongCredentials, viewModel.answer().error)
	}

	@Test
	fun aDeviceWithoutKeysCannotLogIn() = runTest {
		val viewModel = registerForm()
		viewModel.switchMode()

		viewModel.submit("alice", "correct horse", "", ageConfirmed = false)

		assertEquals(AuthError.NoKeysOnThisDevice, viewModel.answer().error)
	}

	@Test
	fun aSecondSubmitIsIgnoredWhileTheFirstIsWorking() = runTest {
		val release = CompletableDeferred<Unit>()
		var requests = 0
		val viewModel = loadedViewModel(clientFor(MockEngine {
			requests++
			release.await()
			accountCreated()
		}))

		viewModel.tryRegister()
		viewModel.tryRegister()
		assertEquals(AuthState.Form(registering = true, working = true), viewModel.state.value)

		release.complete(Unit)
		viewModel.answer()
		assertEquals(1, requests)
	}

	// ---- the two refusals that had no test yet

	/** A client on a device where alice has already registered. */
	private suspend fun clientWithAnAccount(): VeilClient {
		val client = clientFor(MockEngine { accountCreated() })
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		return client
	}

	@Test
	fun aSecondAccountCannotBeRegisteredOnTheSameDevice() = runTest {
		val viewModel = loadedViewModel(clientWithAnAccount())
		viewModel.switchMode()    // it starts on login

		viewModel.tryRegister(username = "bob")

		assertEquals(AuthError.AccountAlreadyOnThisDevice, viewModel.answer().error)
	}

	@Test
	fun anotherUserCannotLogInOnThisDevice() = runTest {
		val viewModel = loadedViewModel(clientWithAnAccount())

		viewModel.submit("bob", "correct horse", "", ageConfirmed = false)

		assertEquals(AuthError.OtherAccountOnThisDevice, viewModel.answer().error)
	}

	@Test
	fun theModeCannotBeSwitchedWhileWorking() = runTest {
		val release = CompletableDeferred<Unit>()
		val viewModel = loadedViewModel(clientFor(MockEngine {
			release.await()
			accountCreated()
		}))
		viewModel.tryRegister()

		viewModel.switchMode()

		assertEquals(AuthState.Form(registering = true, working = true), viewModel.state.value)
		release.complete(Unit)
		viewModel.answer()
	}

	// the ViewModel outlives a logout, so the screen asks it to look again
	@Test
	fun lookingAgainNoticesTheAccountThatNowExists() = runTest {
		val client = clientFor(MockEngine { accountCreated() })
		val viewModel = loadedViewModel(client)
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)

		viewModel.refresh()

		viewModel.state.first { it == AuthState.Form(registering = false) }
	}

	@Test
	fun theUserCanSwitchBetweenTheTwo() = runTest {
		val viewModel = viewModel()
		viewModel.loaded()

		viewModel.switchMode()
		assertEquals(AuthState.Form(registering = false), viewModel.state.value)

		viewModel.switchMode()
		assertEquals(AuthState.Form(registering = true), viewModel.state.value)
	}
}
