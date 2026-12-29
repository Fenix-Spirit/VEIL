import com.spiritfenix.veil.client.unlock.UnlockState
import com.spiritfenix.veil.client.unlock.UnlockViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class UnlockViewModelTest {
	// viewModelScope runs on Dispatchers.Main, and a test has to provide one
	@BeforeTest
	fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterTest
	fun resetMain() = Dispatchers.resetMain()

	/** The first state after the disk has answered. */
	private suspend fun UnlockViewModel.loaded() = state.first { it != UnlockState.Loading }

	@Test
	fun asksToCreateWhenThereIsNoVault() = runTest {
		assertEquals(UnlockState.Form(creating = true), UnlockViewModel(FakeDisk()).loaded())
	}

	@Test
	fun asksToUnlockWhenThereIsAVault() = runTest {
		val disk = FakeDisk()
		disk.openVault()
		assertEquals(UnlockState.Form(creating = false), UnlockViewModel(disk).loaded())
	}
}
