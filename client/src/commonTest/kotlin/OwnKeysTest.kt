import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.client.base64ToBytes
import com.spiritfenix.veil.client.toBase64
import com.spiritfenix.veil.crypto.*
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C5a: the keys one device owns. The private halves stay here,
 * the public halves become the KeyBundle that is sent when registering.
 */
class OwnKeysTest {
	private val suite = assertNotNull(CipherSuites.byId(1))
	private val urlSafe = Regex("[A-Za-z0-9_-]+")

	private fun KeyBundle.allStrings() = listOf(
		identitySigningKey, identityAgreementKey, identityAgreementSignature, signedPrekey.publicKey, signedPrekey.signature,
	) + oneTimePrekeys.map { it.publicKey }

	// ---- bytes to text

	@Test
	fun bytesBecomeTextTheServerAccepts() {
		for (size in 1..64) {
			val bytes = ByteArray(size) { (it * 37 + 251).toByte() }
			val text = bytes.toBase64()
			assertTrue(urlSafe.matches(text), "$size bytes became '$text'")     // no '+', '/' or '='
			assertContentEquals(bytes, text.base64ToBytes())
		}
	}

	@Test
	fun textThatIsNotBase64IsRefused() {
		for (bad in listOf("a+b/", "a b c", "ключ")) {
			assertFailsWith<IllegalArgumentException>("'$bad'") { bad.base64ToBytes() }
		}
	}

	// ---- the bundle

	@Test
	fun theBundleHasTheRightShape() = runTest {
		val bundle = OwnKeys.generate(suite, oneTimePrekeyCount = 5).toKeyBundle()

		assertEquals(1, bundle.suite)
		assertEquals(5, bundle.oneTimePrekeys.size)
		assertEquals(5, bundle.oneTimePrekeys.map { it.id }.toSet().size, "ids must be different")
		assertTrue(bundle.oneTimePrekeys.all { it.id >= 0 } && bundle.signedPrekey.id >= 0)
		for (text in bundle.allStrings()) assertTrue(urlSafe.matches(text), "'$text'")
	}

	@Test
	fun everyKeyIsDifferent() = runTest {
		val bundle = OwnKeys.generate(suite, oneTimePrekeyCount = 5).toKeyBundle()
		assertEquals(10, bundle.allStrings().toSet().size)
	}

	@Test
	fun theBundleContainsNoPrivateKey() = runTest {
		val keys = OwnKeys.generate(suite, oneTimePrekeyCount = 5)
		val published = keys.toKeyBundle().allStrings()
		val private = listOf(keys.signing, keys.agreement, keys.signedPrekey) + keys.oneTimePrekeys.values

		for (pair in private) assertFalse(pair.privateKey.toBase64() in published)
	}

	@Test
	fun someoneElseCanStartAConversationWithThePublishedBundle() = runTest {
		val bob = OwnKeys.generate(suite, oneTimePrekeyCount = 5)
		val alice = OwnKeys.generate(suite, oneTimePrekeyCount = 5)
		val handshake = Handshake(suite)

		// Alice only sees the text that went through the server
		val bundle = bob.toKeyBundle()
		val oneTime = bundle.oneTimePrekeys.last()
		val started = handshake.start(
			alice.agreement,
			PrekeyBundle(
				identitySigningKey = bundle.identitySigningKey.base64ToBytes(),
				identityAgreementKey = bundle.identityAgreementKey.base64ToBytes(),
				identityAgreementSignature = bundle.identityAgreementSignature.base64ToBytes(),
				signedPrekey = bundle.signedPrekey.publicKey.base64ToBytes(),
				signedPrekeySignature = bundle.signedPrekey.signature.base64ToBytes(),
				oneTimePrekey = oneTime.publicKey.base64ToBytes(),
			),
		)

		// Bob finds the private half by the id
		assertEquals(bundle.signedPrekey.id, bob.signedPrekeyId)
		val secret = handshake.answer(
			myIdentity = bob.agreement,
			mySignedPrekey = bob.signedPrekey,
			myOneTimePrekey = assertNotNull(bob.oneTimePrekeys[oneTime.id]),
			theirs = PublicIdentity(alice.signing.publicKey, alice.agreement.publicKey, alice.agreementSignature),
			theirEphemeralKey = started.ephemeralKey,
		)
		assertContentEquals(started.secret, secret)
	}
}
