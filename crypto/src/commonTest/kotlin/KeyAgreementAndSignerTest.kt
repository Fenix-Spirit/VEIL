import com.spiritfenix.veil.crypto.Ed25519Signer
import com.spiritfenix.veil.crypto.KeyAgreement
import com.spiritfenix.veil.crypto.KeyPair
import com.spiritfenix.veil.crypto.Signer
import com.spiritfenix.veil.crypto.X25519KeyAgreement
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C2a: the first two pieces of a cipher suite, behind interfaces that only speak bytes.
 * The rest of VEIL never sees which library or algorithm is used.
 */
class KeyAgreementAndSignerTest {
	private val agreement: KeyAgreement = X25519KeyAgreement
	private val signer: Signer = Ed25519Signer
	private val message = "hello".encodeToByteArray()

	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

	private fun ByteArray.withLastBitFlipped() =
		copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte() }

	// ---- KeyAgreement

	@Test
	fun bothSidesAgreeOnTheSameSecret() = runTest {
		val alice = agreement.generateKeyPair()
		val bob = agreement.generateKeyPair()

		val secret = agreement.agree(alice.privateKey, bob.publicKey)

		assertEquals(32, secret.size)
		assertContentEquals(secret, agreement.agree(bob.privateKey, alice.publicKey))
	}

	@Test
	fun agreementMatchesTheOfficialExample() = runTest {
		// RFC 7748, section 6.1
		assertContentEquals(
			"4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742".hex(),
			agreement.agree(
				privateKey = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a".hex(),
				publicKey = "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f".hex(),
			),
		)
	}

	@Test
	fun aPublicKeyThatForcesAKnownSecretIsRefused() = runTest {
		// with an all-zero public key the "secret" would always be zero, whatever the private key is
		val alice = agreement.generateKeyPair()
		assertFails { agreement.agree(alice.privateKey, ByteArray(32)) }
	}

	// ---- Signer

	@Test
	fun onlyTheRightKeyMessageAndSignatureVerify() = runTest {
		val alice = signer.generateKeyPair()
		val mallory = signer.generateKeyPair()
		val signature = signer.sign(alice.privateKey, message)

		assertTrue(signer.verify(alice.publicKey, message, signature))
		assertFalse(signer.verify(mallory.publicKey, message, signature))
		assertFalse(signer.verify(alice.publicKey, "hellp".encodeToByteArray(), signature))
		assertFalse(signer.verify(alice.publicKey, message, signature.withLastBitFlipped()))
	}

	@Test
	fun signingMatchesTheOfficialExample() = runTest {
		// RFC 8032, section 7.1, test 1 (empty message)
		val signature = ("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e0652249015" +
				"55fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b").hex()
		assertContentEquals(
			signature,
			signer.sign("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60".hex(), ByteArray(0)),
		)
		assertTrue(
			signer.verify("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a".hex(), ByteArray(0), signature)
		)
	}

	@Test
	fun garbageFromTheServerIsJustAnInvalidSignature() = runTest {
		val alice = signer.generateKeyPair()
		val signature = signer.sign(alice.privateKey, message)

		for (bad in listOf(ByteArray(0), ByteArray(5), ByteArray(64), ByteArray(100))) {
			assertFalse(signer.verify(alice.publicKey, message, bad), "signature of ${bad.size} bytes")
		}
		for (bad in listOf(ByteArray(0), ByteArray(5), ByteArray(100))) {
			assertFalse(signer.verify(bad, message, signature), "public key of ${bad.size} bytes")
		}
	}

	// ---- KeyPair

	@Test
	fun aKeyPairNeverPrintsThePrivateKey() {
		val text = KeyPair(publicKey = byteArrayOf(1), privateKey = "s3cret".encodeToByteArray()).toString()
		assertFalse("private" in text.lowercase())
		assertFalse("115" in text, "the bytes of the private key are printed")
	}

	@Test
	fun everyGeneratedKeyPairIsDifferent() = runTest {
		assertFalse(agreement.generateKeyPair().privateKey.contentEquals(agreement.generateKeyPair().privateKey))
		assertFalse(signer.generateKeyPair().privateKey.contentEquals(signer.generateKeyPair().privateKey))
	}
}
