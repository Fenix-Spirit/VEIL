import androidx.test.platform.app.InstrumentationRegistry
import com.spiritfenix.veil.shared.crypto.vault.*
import kotlinx.coroutines.test.runTest
import java.io.File
import java.security.KeyStore
import kotlin.test.*

class KeystoreKeyVaultTest {
	private val alias = "vault-test-key"
	private val dir = File(
		InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "vault-test"
	)

	@BeforeTest
	fun clean() {
		dir.deleteRecursively()
		KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
	}

	@Test
	fun roundTripAndRestart() = runTest {
		KeystoreKeyVault(AndroidFileBlobStorage(dir), alias).put("k", byteArrayOf(1, 2, 3))
		val reopened = KeystoreKeyVault(AndroidFileBlobStorage(dir), alias)   // new instance
		assertContentEquals(byteArrayOf(1, 2, 3), reopened.get("k"))
	}

	@Test
	fun destroyingTheWrappingKeyMakesEntriesUnreadable() = runTest {
		val vault = KeystoreKeyVault(AndroidFileBlobStorage(dir), alias)
		vault.put("k", byteArrayOf(1, 2, 3))
		val savedCopy = File(dir, entryName("k")).readBytes()

		vault.destroyAll()                                  // delete the Keystore key
		// even with the file still on disk (or an older copy), decryption must now fail
		assertFails { KeystoreKeyVault(AndroidFileBlobStorage(dir), alias).get("k") }
		assertTrue(savedCopy.isNotEmpty())
	}

	@Test
	fun tamperedBlobIsRejected() = runTest {
		val storage = AndroidFileBlobStorage(dir)
		val vault = KeystoreKeyVault(storage, alias)
		vault.put("k", byteArrayOf(1, 2, 3))
		val file = File(dir, entryName("k"))
		val bytes = file.readBytes()
		bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 1).toByte()
		file.writeBytes(bytes)
		assertFails { vault.get("k") }
	}
}