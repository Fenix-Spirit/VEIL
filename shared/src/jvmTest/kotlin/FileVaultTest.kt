import com.spiritfenix.veil.shared.crypto.vault.*
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.*

class FileVaultTest {
	private fun tempDir() = Files.createTempDirectory("vault-test")

	@Test
	fun persistsAcrossInstances() = runTest {
		val dir = tempDir()
		PassphraseKeyVault.open(FileBlobStorage(dir), "pw", 1_000).put("k", byteArrayOf(1, 2, 3))
		val again = PassphraseKeyVault.open(FileBlobStorage(dir), "pw", 1_000)
		assertContentEquals(byteArrayOf(1, 2, 3), again.get("k"))
	}

	@Test
	fun directoryIsOwnerOnlyOnPosix() {
		val dir = tempDir().resolve("v")
		FileBlobStorage(dir)
		if ("posix" !in dir.fileSystem.supportedFileAttributeViews()) return
		assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(dir))
	}

	// Documents a known limit: destroy removes the entry, but an OLDER COPY of the file
	// is still readable with the passphrase. Passing means the limit is real.
	@Test
	fun destroyDoesNotDefeatAnOlderCopy() = runTest {
		val dir = tempDir()
		val vault = PassphraseKeyVault.open(FileBlobStorage(dir), "pw", 1_000)
		vault.put("k", byteArrayOf(9))
		val saved = Files.readAllBytes(dir.resolve(entryName("k")))

		vault.destroy("k")
		assertNull(vault.get("k"))                                 // gone through the API

		Files.write(dir.resolve(entryName("k")), saved)            // a copy made earlier
		val reopened = PassphraseKeyVault.open(FileBlobStorage(dir), "pw", 1_000)
		assertContentEquals(byteArrayOf(9), reopened.get("k"))     // still decryptable
	}
}