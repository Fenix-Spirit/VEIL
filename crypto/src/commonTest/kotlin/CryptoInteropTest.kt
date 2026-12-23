import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.EdDSA
import dev.whyoleg.cryptography.algorithms.XDH
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.*

class CryptoInteropTest {
	private val provider = CryptographyProvider.Default
	private val aesGcm = provider.get(AES.GCM)

	@Test
	fun x25519PublicKeyRawRoundTrip() = runTest {
		val xdh = provider.get(XDH)
		val alice = xdh.keyPairGenerator(XDH.Curve.X25519).generateKey()
		val bob = xdh.keyPairGenerator(XDH.Curve.X25519).generateKey()

		val raw = bob.publicKey.encodeToByteArray(XDH.PublicKey.Format.RAW)
		assertEquals(32, raw.size)
		val wire = Base64.UrlSafe.encode(raw)
		val bobAgain = xdh.publicKeyDecoder(XDH.Curve.X25519)
			.decodeFromByteArray(XDH.PublicKey.Format.RAW, Base64.UrlSafe.decode(wire))

		val direct = alice.privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(bob.publicKey)
		val viaWire = alice.privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(bobAgain)
		assertContentEquals(direct, viaWire)
	}

	@Test
	fun ed25519PublicKeyRawRoundTrip() = runTest {
		val eddsa = provider.get(EdDSA)
		val keys = eddsa.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
		val msg = "hello".encodeToByteArray()
		val sig = keys.privateKey.signatureGenerator().generateSignature(msg)

		val raw = keys.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW)
		assertEquals(32, raw.size)
		val imported = eddsa.publicKeyDecoder(EdDSA.Curve.Ed25519)
			.decodeFromByteArray(EdDSA.PublicKey.Format.RAW, raw)
		assertTrue(imported.signatureVerifier().tryVerifySignature(msg, sig))
	}

	// Step 1: run once on one platform, copy the printed values (test report or --info).
	// Repeat on another platform and keep both pairs, so you test both directions.
	@Test
	fun printInteropFixture() = runTest {
		val key = aesGcm.keyGenerator().generateKey()
		val raw = key.encodeToByteArray(AES.Key.Format.RAW)
		val ct = key.cipher().encrypt("interop-ok".encodeToByteArray())
		println("FIXTURE_KEY=" + Base64.UrlSafe.encode(raw))
		println("FIXTURE_CT=" + Base64.UrlSafe.encode(ct))
	}

	// Step 2: paste the values below. It fails until you do, so it can't pass by accident.
	private val fixtures: Map<String, Pair<String, String>> = mapOf(
		"jvm" to ("ZC5OCJjQ4CIr9Rzg7X6bao8hrfdwdTF3JeuN04z_ZtQ=" to "asFypmkLOyRhxIqArIzhuNkWrsy5oaFMHATVKBBGpjtsMvBLO-4="),
		"wasm" to ("DGRrup3QZ7de5xxEACTtVrGOP9YZCoB-_SRNULXvNn8=" to "i6hc6ORMXwHuWSjdael8MCs6dQe7vEG0DIsAJJRdPir8RLEFccs="),
		"android" to ("bQbbjOesMGceuqMfEhq0PgZzMQZ3ObkH5uio4m8MjbU=" to "6Qs5RObGDgNBO97nrp0UILa1kz2Jek2RoQ3Gs9x71AFt96lU6XM="),
	)

	@Test
	fun decryptsFixturesFromAllPlatforms() = runTest {
		for ((origin, pair) in fixtures) {
			val (k, c) = pair
			assertNotEquals("PASTE", k, "Paste the $origin fixture first")
			val key = aesGcm.keyDecoder()
				.decodeFromByteArray(AES.Key.Format.RAW, Base64.UrlSafe.decode(k))
			val pt = key.cipher().decrypt(Base64.UrlSafe.decode(c)).decodeToString()
			assertEquals("interop-ok", pt, "fixture from $origin")
		}
	}
}