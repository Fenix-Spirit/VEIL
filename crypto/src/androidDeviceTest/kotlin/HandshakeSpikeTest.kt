import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.XDH
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class HandshakeSpikeTest {
	private val provider = CryptographyProvider.Default

	@Test
	fun x25519AgreementMatches() = runTest {
		val xdh = provider.get(XDH)
		val user1 = xdh.keyPairGenerator(XDH.Curve.X25519).generateKey()
		val user2 = xdh.keyPairGenerator(XDH.Curve.X25519).generateKey()

		val a = user1.privateKey.sharedSecretGenerator()
			.generateSharedSecretToByteArray(user2.publicKey)
		val b = user2.privateKey.sharedSecretGenerator()
			.generateSharedSecretToByteArray(user1.publicKey)

		assertContentEquals(a, b)
	}

	@Test
	fun aesGcmRoundTrip() = runTest {
		val key = provider.get(AES.GCM).keyGenerator().generateKey()
		val cipher = key.cipher()
		val ct = cipher.encrypt("hello".encodeToByteArray())
		assertEquals("hello", cipher.decrypt(ct).decodeToString())
	}
}