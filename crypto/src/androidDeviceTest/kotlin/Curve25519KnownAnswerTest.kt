import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.EdDSA
import dev.whyoleg.cryptography.algorithms.XDH
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class Curve25519KnownAnswerTest {
	private val provider = CryptographyProvider.Default
	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

	// RFC 7748, section 6.1 (verify the vectors against the RFC)
	@Test
	fun x25519Rfc7748() = runTest {
		val xdh = provider.get(XDH)
		val alicePrivate = xdh.privateKeyDecoder(XDH.Curve.X25519).decodeFromByteArray(
			XDH.PrivateKey.Format.RAW,
			"77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a".hex(),
		)
		val bobPublic = xdh.publicKeyDecoder(XDH.Curve.X25519).decodeFromByteArray(
			XDH.PublicKey.Format.RAW,
			"de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f".hex(),
		)
		val shared = alicePrivate.sharedSecretGenerator().generateSharedSecretToByteArray(bobPublic)
		assertContentEquals(
			"4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742".hex(),
			shared,
		)
	}

	// RFC 8032, section 7.1, test 1 (empty message; verify against the RFC)
	@Test
	fun ed25519Rfc8032() = runTest {
		val eddsa = provider.get(EdDSA)
		val publicKey = eddsa.publicKeyDecoder(EdDSA.Curve.Ed25519).decodeFromByteArray(
			EdDSA.PublicKey.Format.RAW,
			"d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a".hex(),
		)
		val signature = ("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e0652249015" +
				"55fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b").hex()

		// 1. a standard signature must verify
		assertTrue(publicKey.signatureVerifier().tryVerifySignature(ByteArray(0), signature))

		// 2. Ed25519 is deterministic: signing with the RFC private key must reproduce it
		val privateKey = eddsa.privateKeyDecoder(EdDSA.Curve.Ed25519).decodeFromByteArray(
			EdDSA.PrivateKey.Format.RAW,
			"9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60".hex(),
		)
		assertContentEquals(signature, privateKey.signatureGenerator().generateSignature(ByteArray(0)))
	}
}