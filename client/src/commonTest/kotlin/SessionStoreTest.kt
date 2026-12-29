import com.spiritfenix.veil.client.auth.Account
import com.spiritfenix.veil.client.auth.AccountStore
import com.spiritfenix.veil.client.auth.SESSION_ID
import com.spiritfenix.veil.client.auth.SessionStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step C17b, part 1: the refresh token is kept in the vault, so a restart needs no account password. */
class SessionStoreTest {
	@Test
	fun aNewDeviceHasNoSession() = runTest {
		assertNull(SessionStore(FakeDisk().openVault()).load())
	}

	@Test
	fun theRefreshTokenSurvivesARestart() = runTest {
		val disk = FakeDisk()
		SessionStore(disk.openVault()).save("refresh-1")

		assertEquals("refresh-1", SessionStore(disk.openVault()).load())
	}

	@Test
	fun savingAgainReplacesTheToken() = runTest {
		val store = SessionStore(FakeDisk().openVault())
		store.save("refresh-1")
		store.save("refresh-2")

		// using refresh-1 again would look like theft to the server
		assertEquals("refresh-2", store.load())
	}

	@Test
	fun aDeletedSessionIsGoneAlsoFromTheDisk() = runTest {
		val disk = FakeDisk()
		val store = SessionStore(disk.openVault())
		val filesBefore = disk.files.keys.toSet()
		store.save("refresh-1")

		store.delete()

		assertNull(store.load())
		assertNull(SessionStore(disk.openVault()).load())
		assertEquals(filesBefore, disk.files.keys.toSet())
	}

	@Test
	fun deletingWithoutASessionDoesNothing() = runTest {
		val store = SessionStore(FakeDisk().openVault())

		store.delete()

		assertNull(store.load())
	}

	@Test
	fun deletingTheSessionKeepsTheAccount() = runTest {
		val vault = FakeDisk().openVault()
		val alice = Account(handle = "alice@server", deviceId = "d1")
		AccountStore(vault).save(alice)
		SessionStore(vault).save("refresh-1")

		SessionStore(vault).delete()

		// the device is still Alice's: she only has to type her password again
		assertEquals(alice, AccountStore(vault).load())
	}

	@Test
	fun theTokenIsNotReadableOnTheDisk() = runTest {
		val disk = FakeDisk()
		SessionStore(disk.openVault()).save("refresh-1")

		val everything = disk.files.values.joinToString("\n") { it.decodeToString() }
		assertFalse("refresh-1" in everything)
	}

	@Test
	fun aFormatFromANewerVersionIsRefused() = runTest {
		val vault = FakeDisk().openVault()
		val store = SessionStore(vault)
		store.save("refresh-1")
		val text = assertNotNull(vault.get(SESSION_ID)).decodeToString()
		assertTrue("\"v\":1" in text, "the saved data must say which format it uses")
		vault.put(SESSION_ID, text.replace("\"v\":1", "\"v\":2").encodeToByteArray())

		assertFailsWith<IllegalStateException> { store.load() }
	}
}
