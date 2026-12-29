import com.spiritfenix.veil.client.auth.ACCOUNT_ID
import com.spiritfenix.veil.client.auth.Account
import com.spiritfenix.veil.client.auth.AccountStore
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step C15b: the app remembers which account and which device it is, also after a restart. */
class AccountStoreTest {
	private val alice = Account(handle = "alice@server", deviceId = "d1")

	@Test
	fun aNewDeviceHasNoAccount() = runTest {
		assertNull(AccountStore(FakeDisk().openVault()).load())
	}

	@Test
	fun theAccountSurvivesARestart() = runTest {
		val disk = FakeDisk()
		AccountStore(disk.openVault()).save(alice)

		assertEquals(alice, AccountStore(disk.openVault()).load())
	}

	@Test
	fun savingAgainReplacesTheAccount() = runTest {
		val store = AccountStore(FakeDisk().openVault())
		store.save(alice)
		val newDevice = Account(handle = "alice@server", deviceId = "d2")
		store.save(newDevice)

		assertEquals(newDevice, store.load())
	}

	@Test
	fun theHandleIsNotReadableOnTheDisk() = runTest {
		val disk = FakeDisk()
		AccountStore(disk.openVault()).save(alice)

		val everything = disk.files.values.joinToString("\n") { it.decodeToString() }
		assertFalse("alice" in everything)
	}

	@Test
	fun aFormatFromANewerVersionIsRefused() = runTest {
		val vault = FakeDisk().openVault()
		val store = AccountStore(vault)
		store.save(alice)
		val text = assertNotNull(vault.get(ACCOUNT_ID)).decodeToString()
		assertTrue("\"v\":1" in text, "the saved data must say which format it uses")
		vault.put(ACCOUNT_ID, text.replace("\"v\":1", "\"v\":2").encodeToByteArray())

		assertFailsWith<IllegalStateException> { store.load() }
	}

	// ---- registering saves the account

	private suspend fun VeilClient.registerAlice() =
		register("Alice", "correct horse", termsVersion = 1, ageConfirmed = true)

	@Test
	fun registeringSavesWhatTheServerAnswered() = runTest {
		val disk = FakeDisk()

		// the user typed "Alice", but the server answers "alice@server" and device "d1"
		VeilClient("https://veil.test", MockEngine { accountCreated() }, disk.openVault()).registerAlice()

		assertEquals(alice, AccountStore(disk.openVault()).load())
	}

	@Test
	fun aTakenUsernameSavesNoAccount() = runTest {
		val vault = FakeDisk().openVault()
		val engine = MockEngine { respond("", HttpStatusCode.Conflict) }

		VeilClient("https://veil.test", engine, vault).registerAlice()

		assertNull(AccountStore(vault).load())
	}

	@Test
	fun aFullDiskWhileSavingTheAccountIsNotHidden() = runTest {
		val vault = FakeDisk().openVault()
		// one write is allowed: the keys. The second one, the account, fails.
		val fullDisk = CrashingVault(vault, allowedPuts = 1)

		assertFailsWith<IllegalStateException> {
			VeilClient("https://veil.test", MockEngine { accountCreated() }, fullDisk).registerAlice()
		}

		// the keys are still there, so logging in can repair this later
		assertNotNull(KeyStore(vault).loadOwnKeys())
	}
}
