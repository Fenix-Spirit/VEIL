import com.spiritfenix.veil.storage.vault.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class InMemoryBlobStorage : BlobStorage {
	val map = mutableMapOf<String, ByteArray>()
	override suspend fun read(name: String) = map[name]?.copyOf()
	override suspend fun write(name: String, data: ByteArray) { map[name] = data.copyOf() }
	override suspend fun delete(name: String) { map.remove(name) }
}

class PassphraseKeyVaultTest {
	// Low iteration count keeps these fast; the real count is covered by the PBKDF2 timing test.
	private suspend fun open(s: BlobStorage, pass: String = "correct horse") =
		PassphraseKeyVault.open(s, pass, iterations = 1_000)

	@Test
	fun putGetRoundTrip() = runTest {
		val vault = open(InMemoryBlobStorage())
		vault.put("k", byteArrayOf(1, 2, 3))
		assertContentEquals(byteArrayOf(1, 2, 3), vault.get("k"))
		assertNull(vault.get("missing"))
	}

	@Test
	fun survivesRestart() = runTest {
		val storage = InMemoryBlobStorage()
		open(storage).put("k", byteArrayOf(7))
		val reopened = open(storage)                      // a "restart": new instance, same storage
		assertContentEquals(byteArrayOf(7), reopened.get("k"))
	}

	@Test
	fun destroyRemovesTheEntry() = runTest {
		val vault = open(InMemoryBlobStorage())
		vault.put("k", byteArrayOf(1))
		vault.destroy("k")
		assertNull(vault.get("k"))
	}

	@Test
	fun existsOnlyAfterTheVaultWasCreated() = runTest {
		val storage = InMemoryBlobStorage()
		assertFalse(PassphraseKeyVault.exists(storage))
		open(storage)
		assertTrue(PassphraseKeyVault.exists(storage))
	}

	// the app can stop between writing the salt and writing the check value
	@Test
	fun aHalfCreatedVaultDoesNotExist() = runTest {
		val storage = InMemoryBlobStorage()
		open(storage)
		storage.delete("vault.check")
		assertFalse(PassphraseKeyVault.exists(storage))
	}

	// ---- the vault remembers how many iterations it was created with

	@Test
	fun aChangedDefaultStillOpensAnOldVault() = runTest {
		val storage = InMemoryBlobStorage()
		open(storage).put("k", byteArrayOf(7))

		// a later version of the app, with a higher default
		val reopened = PassphraseKeyVault.open(storage, "correct horse", iterations = 2_000)

		assertContentEquals(byteArrayOf(7), reopened.get("k"))
	}

	@Test
	fun aNewVaultIgnoresACountThatWasAlreadyThere() = runTest {
		val storage = InMemoryBlobStorage()
		storage.write("vault.iterations", "1".encodeToByteArray())

		open(storage)

		assertEquals("1000", storage.map["vault.iterations"]?.decodeToString())
	}

	@Test
	fun wrongPassphraseFailsCleanly() = runTest {
		val storage = InMemoryBlobStorage()
		open(storage).put("k", byteArrayOf(1))
		assertFailsWith<WrongPassphraseException> { open(storage, "wrong horse") }
	}

	@Test
	fun tamperedBlobIsRejected() = runTest {
		val storage = InMemoryBlobStorage()
		val vault = open(storage)
		vault.put("k", byteArrayOf(1, 2, 3))
		val name = entryName("k")
		val blob = storage.map[name]!!
		blob[blob.lastIndex] = (blob[blob.lastIndex].toInt() xor 1).toByte()
		assertFails { vault.get("k") }
	}

	@Test
	fun entriesAreBoundToTheirId() = runTest {
		val storage = InMemoryBlobStorage()
		val vault = open(storage)
		vault.put("a", byteArrayOf(1))
		vault.put("b", byteArrayOf(2))
		// Swap the stored blobs: the associated data (the id) must make this fail.
		val a = storage.map[entryName("a")]!!
		storage.map[entryName("a")] = storage.map[entryName("b")]!!
		storage.map[entryName("b")] = a
		assertFails { vault.get("a") }
	}
}