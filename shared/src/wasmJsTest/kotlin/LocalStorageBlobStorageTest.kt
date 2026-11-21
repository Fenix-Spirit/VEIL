import com.spiritfenix.veil.shared.crypto.vault.LocalStorageBlobStorage
import com.spiritfenix.veil.shared.crypto.vault.PassphraseKeyVault
import com.spiritfenix.veil.shared.crypto.vault.WrongPassphraseException
import com.spiritfenix.veil.shared.crypto.vault.entryName
import kotlinx.browser.localStorage
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.*

class LocalStorageBlobStorageTest {
	private val prefix = "vault-test:"

	private suspend fun open(pass: String = "pw") =
		PassphraseKeyVault.open(LocalStorageBlobStorage(prefix), pass, iterations = 1_000)

	@BeforeTest
	fun clearStorage() {
		localStorage.clear()    // start from an empty browser storage for this test page
	}

	@Test
	fun persistsAcrossInstances() = runTest {
		open().put("k", byteArrayOf(1, 2, 3))
		val again = open()		// new vault object, same browser storage
		assertContentEquals(byteArrayOf(1, 2, 3), again.get("k"))
	}

	@Test
	fun destroyRemovesTheStoredEntry() = runTest {
		val vault = open()
		vault.put("k", byteArrayOf(1))
		assertNotNull(localStorage.getItem(prefix + entryName("k")))
		vault.destroy("k")
		assertNull(localStorage.getItem(prefix + entryName("k")))
		assertNull(vault.get("k"))
	}

	@Test
	fun wrongPassphraseFailsOverBrowserStorage() = runTest {
		open().put("k", byteArrayOf(1))
		assertFailsWith<WrongPassphraseException> { open("wrong") }
	}

	@Test
	fun storedValuesDoNotContainThePlaintextKey() = runTest {
		val secret = ByteArray(32) { (it + 100).toByte() }
		open().put("k", secret)

		val plainAsBase64 = Base64.encode(secret)
		for (i in 0 until localStorage.length) {
			val key = localStorage.key(i) ?: continue
			val value = localStorage.getItem(key) ?: continue
			assertFalse(plainAsBase64 in value, "plaintext key found in $key")
		}
	}
}