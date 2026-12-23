import com.spiritfenix.veil.crypto.Aead
import com.spiritfenix.veil.crypto.AesGcmAead
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.DecryptionFailed
import com.spiritfenix.veil.crypto.HkdfSha256
import com.spiritfenix.veil.crypto.Kdf
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C2b: the other two pieces of a cipher suite (encryption and key derivation),
 * and the registry that finds a suite by its id.
 */
class CipherSuiteTest {
	private val aead: Aead = AesGcmAead
	private val kdf: Kdf = HkdfSha256
	private val key = ByteArray(32) { it.toByte() }
	private val header = "header".encodeToByteArray()
	private val hello = "hello".encodeToByteArray()

	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

	private fun ByteArray.withBitFlippedAt(index: Int) =
		copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }

	// ---- Aead

	@Test
	fun whatIsSealedCanBeOpened() = runTest {
		val sealed = aead.seal(key, hello, header)
		assertContentEquals(hello, aead.open(key, sealed, header))
	}

	@Test
	fun openingMatchesKnownValues() = runTest {
		// AES-256-GCM: IV (12 bytes) || ciphertext || tag (16 bytes), values computed with another library
		val sealed = ("000102030405060708090a0b" + "2f67ba77aa152c09ffa3777d4e99048f85ecf11043").hex()
		assertContentEquals(hello, aead.open(key, sealed, header))
	}

	@Test
	fun sealingTheSameTextTwiceLooksDifferent() = runTest {
		assertFalse(aead.seal(key, hello, header).contentEquals(aead.seal(key, hello, header)))
	}

	@Test
	fun anyChangeMakesOpeningFail() = runTest {
		val sealed = aead.seal(key, hello, header)
		for (i in sealed.indices) {
			assertFailsWith<DecryptionFailed>("byte $i") { aead.open(key, sealed.withBitFlippedAt(i), header) }
		}
		assertFailsWith<DecryptionFailed>("wrong key") { aead.open(key.withBitFlippedAt(0), sealed, header) }
		assertFailsWith<DecryptionFailed>("wrong header") { aead.open(key, sealed, "other".encodeToByteArray()) }
	}

	@Test
	fun garbageFromTheServerFailsTheSameWay() = runTest {
		for (size in listOf(0, 5, 12, 27, 100)) {
			assertFailsWith<DecryptionFailed>("$size bytes") { aead.open(key, ByteArray(size), header) }
		}
	}

	@Test
	fun onlyKeysOf32BytesAreAccepted() = runTest {
		// AES also accepts 16 bytes: without a check, a bug would silently give weaker encryption
		val sealed = aead.seal(key, hello, header)
		for (size in listOf(0, 16, 24, 33)) {
			assertFailsWith<IllegalArgumentException>("seal, $size bytes") { aead.seal(ByteArray(size), hello, header) }
			assertFailsWith<IllegalArgumentException>("open, $size bytes") { aead.open(ByteArray(size), sealed, header) }
		}
	}

	// ---- Kdf

	@Test
	fun derivingMatchesTheOfficialExample() = runTest {
		// RFC 5869, appendix A.3 (no salt, empty info), first 32 bytes
		assertContentEquals(
			"8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d".hex(),
			kdf.derive(ByteArray(22) { 0x0b }, ""),
		)
	}

	@Test
	fun differentLabelsGiveUnrelatedKeys() = runTest {
		assertEquals(32, kdf.derive(key, "msg").size)
		assertFalse(kdf.derive(key, "msg").contentEquals(kdf.derive(key, "chain")))
	}

	// ---- Registry

	@Test
	fun suiteOneIsFoundByItsId() {
		assertEquals(1, assertNotNull(CipherSuites.byId(1)).id)
	}

	@Test
	fun unknownSuitesAreNotFound() {
		for (id in listOf(-1, 0, 2, 99)) assertNull(CipherSuites.byId(id), "suite $id")
	}

	@Test
	fun theFourPiecesOfSuiteOneWorkTogether() = runTest {
		val suite = assertNotNull(CipherSuites.byId(1))
		val alice = suite.agreement.generateKeyPair()
		val bob = suite.agreement.generateKeyPair()
		val identity = suite.signer.generateKeyPair()

		// Bob's public key is signed, Alice checks it before using it
		val signature = suite.signer.sign(identity.privateKey, bob.publicKey)
		assertTrue(suite.signer.verify(identity.publicKey, bob.publicKey, signature))

		val aliceKey = suite.kdf.derive(suite.agreement.agree(alice.privateKey, bob.publicKey), "test")
		val bobKey = suite.kdf.derive(suite.agreement.agree(bob.privateKey, alice.publicKey), "test")
		val sealed = suite.aead.seal(aliceKey, hello, header)
		assertContentEquals(hello, suite.aead.open(bobKey, sealed, header))
	}
}
