import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.auth.Account
import com.spiritfenix.veil.client.auth.AccountStore
import com.spiritfenix.veil.client.auth.AuthState
import com.spiritfenix.veil.client.auth.AuthViewModel
import io.ktor.client.engine.mock.MockEngine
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
