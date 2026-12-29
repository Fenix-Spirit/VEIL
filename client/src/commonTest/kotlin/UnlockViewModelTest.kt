import com.spiritfenix.veil.client.unlock.UnlockError
import com.spiritfenix.veil.client.unlock.UnlockState
import com.spiritfenix.veil.client.unlock.UnlockViewModel
import com.spiritfenix.veil.storage.vault.BlobStorage
import com.spiritfenix.veil.storage.vault.PassphraseKeyVault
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
class UnlockViewModelTest {
	// viewModelScope runs on Dispatchers.Main, and a test has to provide one
	@BeforeTest
	fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterTest
	fun resetMain() = Dispatchers.resetMain()

	// few iterations, the same as FakeDisk.openVault()
	private fun viewModel(disk: BlobStorage) = UnlockViewModel(disk, iterations = 1_000)

	/** The first state after the disk has answered. */
	private suspend fun UnlockViewModel.loaded() = state.first { it != UnlockState.Loading }

	/** The first state after the work of a submit has ended. */
	private suspend fun UnlockViewModel.answer() =
		state.first { it is UnlockState.Unlocked || (it is UnlockState.Form && !it.working) }

	@Test
	fun asksToCreateWhenThereIsNoVault() = runTest {
		assertEquals(UnlockState.Form(creating = true), viewModel(FakeDisk()).loaded())
	}

	@Test
	fun asksToUnlockWhenThereIsAVault() = runTest {
		val disk = FakeDisk()
		disk.openVault()
		assertEquals(UnlockState.Form(creating = false), viewModel(disk).loaded())
	}

	// ---- submitting

	@Test
	fun differentPassphrasesCreateNoVault() = runTest {
		val disk = FakeDisk()
		val viewModel = viewModel(disk)
		viewModel.loaded()

		viewModel.submit("correct horse", "correct hose")

		assertEquals(UnlockState.Form(creating = true, error = UnlockError.PassphrasesDiffer), viewModel.answer())
		assertTrue(disk.files.isEmpty())
	}

	@Test
	fun creatingAVaultUnlocksIt() = runTest {
		val disk = FakeDisk()
		val viewModel = viewModel(disk)
		viewModel.loaded()

		viewModel.submit("correct horse", "correct horse")

		assertIs<UnlockState.Unlocked>(viewModel.answer())
		assertTrue(PassphraseKeyVault.exists(disk))
	}

	@Test
	fun theRightPassphraseOpensTheExistingVault() = runTest {
		val disk = FakeDisk()
		disk.openVault().put("k", byteArrayOf(1, 2, 3))
		val viewModel = viewModel(disk)
		viewModel.loaded()

		viewModel.submit("correct horse", "")    // there is no second field when unlocking

		val unlocked = assertIs<UnlockState.Unlocked>(viewModel.answer())
		assertContentEquals(byteArrayOf(1, 2, 3), unlocked.vault.get("k"))
	}

	@Test
	fun aWrongPassphraseIsReported() = runTest {
		val disk = FakeDisk()
		disk.openVault()
		val viewModel = viewModel(disk)
		viewModel.loaded()

		viewModel.submit("wrong horse", "")

		assertEquals(UnlockState.Form(creating = false, error = UnlockError.WrongPassphrase), viewModel.answer())
	}

	// ---- question 11: a new passphrase has at least 12 characters

	@Test
	fun elevenCharactersAreTooShort() = runTest {
		val disk = FakeDisk()
		val viewModel = viewModel(disk)
		viewModel.loaded()

		viewModel.submit("correct hor", "correct hor")

		assertEquals(UnlockState.Form(creating = true, error = UnlockError.PassphraseTooShort), viewModel.answer())
		assertTrue(disk.files.isEmpty())
	}

	@Test
	fun twelveCharactersAreEnough() = runTest {
		val viewModel = viewModel(FakeDisk())
		viewModel.loaded()

		viewModel.submit("correct hors", "correct hors")

		assertIs<UnlockState.Unlocked>(viewModel.answer())
	}

	@Test
	fun aSecondSubmitIsIgnoredWhileTheFirstIsWorking() = runTest {
		val disk = SlowDisk()
		val viewModel = viewModel(disk)
		viewModel.loaded()

		viewModel.submit("correct horse", "correct horse")
		viewModel.submit("correct horse", "correct horse")

		assertEquals(UnlockState.Form(creating = true, working = true), viewModel.state.value)
		assertEquals(1, disk.saltReads)

		disk.release.complete(Unit)
		assertIs<UnlockState.Unlocked>(viewModel.answer())
	}
}

/** A disk that doesn't answer about the salt until [release] is completed. */
private class SlowDisk(private val disk: FakeDisk = FakeDisk()) : BlobStorage by disk {
	val release = CompletableDeferred<Unit>()
	var saltReads = 0

	override suspend fun read(name: String): ByteArray? {
		if (name == "vault.salt") {
			saltReads++
			release.await()
		}
		return disk.read(name)
	}
}
