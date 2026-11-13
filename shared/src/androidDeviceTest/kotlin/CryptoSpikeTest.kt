import com.spiritfenix.veil.shared.crypto.HashRatchet
import com.spiritfenix.veil.shared.crypto.RatchetError
import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.BinarySize.Companion.bytes
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class CryptoSpikeTest {
	private val provider = CryptographyProvider.Default
	private val aesGcm = provider.get(AES.GCM)

	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

	private suspend fun aesKey(raw: ByteArray) =
		aesGcm.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, raw)

	@Test
	fun sessionKeyFromX25519AndHkdf() = runTest {
		val xdh = provider.get(XDH)
		val alice = xdh.keyPairGenerator(XDH.Curve.X25519).generateKey()
		val bob = xdh.keyPairGenerator(XDH.Curve.X25519).generateKey()
		val sa = alice.privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(bob.publicKey)
		val sb = bob.privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(alice.publicKey)

		suspend fun session(secret: ByteArray) = aesKey(
			provider.get(HKDF).secretDerivation(
				digest = SHA256, outputSize = 256.bits,
				salt = ByteArray(32), info = "spike-session".encodeToByteArray(),
			).deriveSecretToByteArray(secret)
		)
		val ct = session(sa).cipher().encrypt("hello".encodeToByteArray())
		assertEquals("hello", session(sb).cipher().decrypt(ct).decodeToString())
	}

	@Test
	fun ed25519SignVerifyAndTamper() = runTest {
		val keys = provider.get(EdDSA).keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
		val msg = "hello".encodeToByteArray()
		val sig = keys.privateKey.signatureGenerator().generateSignature(msg)
		val verifier = keys.publicKey.signatureVerifier()
		assertTrue(verifier.tryVerifySignature(msg, sig))
		assertFalse(verifier.tryVerifySignature("hellp".encodeToByteArray(), sig))
	}

	@Test
	fun aesGcmDetectsTamperingAndWrongAad() = runTest {
		val key = aesGcm.keyGenerator().generateKey()
		assertEquals(32, key.encodeToByteArray(AES.Key.Format.RAW).size) // default is 256-bit
		val cipher = key.cipher()
		val aad = "ctx".encodeToByteArray()
		val ct = cipher.encrypt("secret".encodeToByteArray(), associatedData = aad)

		val tampered = ct.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte() }
		assertFails { cipher.decrypt(tampered, associatedData = aad) }
		assertFails { cipher.decrypt(ct, associatedData = "other".encodeToByteArray()) }
		assertEquals("secret", cipher.decrypt(ct, associatedData = aad).decodeToString())
	}

	// RFC 5869, Appendix A.1 (verify the vector against the RFC)
	@Test
	fun hkdfKnownAnswer() = runTest {
		val ikm = ByteArray(22) { 0x0b }
		val salt = "000102030405060708090a0b0c".hex()
		val info = "f0f1f2f3f4f5f6f7f8f9".hex()
		val okm = provider.get(HKDF).secretDerivation(SHA256, 42.bytes, salt, info)
			.deriveSecretToByteArray(ikm)
		assertContentEquals(
			"3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865".hex(),
			okm,
		)
	}

	@Test
	fun ratchetInOrderReplayAndGap() = runTest {
		val root = ByteArray(32) { it.toByte() }
		val sender = HashRatchet(root)
		val receiver = HashRatchet(root)

		repeat(3) { n ->
			val ct = aesKey(sender.next()).cipher().encrypt("m$n".encodeToByteArray())
			val pt = aesKey(receiver.keyFor(n)).cipher().decrypt(ct).decodeToString()
			assertEquals("m$n", pt)
		}
		assertFailsWith<RatchetError.Replay> { receiver.keyFor(0) }          // replay
		assertFailsWith<RatchetError.Gap> { HashRatchet(root).keyFor(2) }    // dropped messages
	}

	@Test
	fun thousandRatchetSteps() = runTest {
		val r = HashRatchet(ByteArray(32))
		val t = measureTime { repeat(1000) { r.next() } }
		println("1000 ratchet steps: $t")
		assertTrue(t < 30.seconds)
	}

	@Test
	fun pbkdf2PropertiesAndTiming() = runTest {
		val pbkdf2 = CryptographyProvider.Default.get(PBKDF2)

		suspend fun derive(pass: String, salt: ByteArray) =
			pbkdf2.secretDerivation(
				digest = SHA256, iterations = 600_000, outputSize = 256.bits, salt = salt,
			).deriveSecretToByteArray(pass.encodeToByteArray())

		val salt1 = ByteArray(16) { it.toByte() }
		val salt2 = ByteArray(16) { (it + 1).toByte() }

		// Time a single derivation: this is what the user waits for at every vault unlock.
		lateinit var a: ByteArray
		val t = measureTime { a = derive("correct horse", salt1) }
		println("PBKDF2 600k iterations: $t")

		assertEquals(32, a.size)
		assertContentEquals(a, derive("correct horse", salt1))       // deterministic
		assertFalse(a.contentEquals(derive("wrong horse", salt1)))      // wrong passphrase
		assertFalse(a.contentEquals(derive("correct horse", salt2)))    // different salt
	}
}