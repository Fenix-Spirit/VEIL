import com.spiritfenix.veil.crypto.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C3a: two people get the same secret, even if one of them is offline.
 * Alice starts from the keys Bob published on the server; Bob answers later from Alice's first message.
 */
class HandshakeTest {
	private val suite = assertNotNull(CipherSuites.byId(1))
	private val handshake = Handshake(suite)

	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

	/** Everything Bob keeps on his device. */
	private class Bob(val signing: KeyPair, val identity: KeyPair, val signedPrekey: KeyPair, val oneTimePrekey: KeyPair)

	private suspend fun newBob() = Bob(
		signing = suite.signer.generateKeyPair(),
		identity = suite.agreement.generateKeyPair(),
		signedPrekey = suite.agreement.generateKeyPair(),
		oneTimePrekey = suite.agreement.generateKeyPair(),
	)

	private suspend fun Bob.sign(role: KeyRole, publicKey: ByteArray) =
		handshake.signKey(signing.privateKey, role, publicKey)

	/** What the server gives Alice. The parameters let a test tamper with it. */
	private suspend fun Bob.bundle(
		agreementKey: ByteArray = identity.publicKey,
		agreementSignature: ByteArray? = null,
		prekey: ByteArray = signedPrekey.publicKey,
		prekeySignature: ByteArray? = null,
		oneTime: ByteArray? = oneTimePrekey.publicKey,
	) = PrekeyBundle(
		identitySigningKey = signing.publicKey,
		identityAgreementKey = agreementKey,
		identityAgreementSignature = agreementSignature ?: sign(KeyRole.IDENTITY_AGREEMENT, identity.publicKey),
		signedPrekey = prekey,
		signedPrekeySignature = prekeySignature ?: sign(KeyRole.SIGNED_PREKEY, signedPrekey.publicKey),
		oneTimePrekey = oneTime,
	)

	/** [agreementKey] signed by a signing key made just for it: what an honest sender puts in the first message. */
	private suspend fun signedIdentity(agreementKey: ByteArray): PublicIdentity {
		val signing = suite.signer.generateKeyPair()
		val signature = handshake.signKey(signing.privateKey, KeyRole.IDENTITY_AGREEMENT, agreementKey)
		return PublicIdentity(signing.publicKey, agreementKey, signature)
	}

	private suspend fun Bob.answer(
		theirIdentityKey: ByteArray,
		theirEphemeralKey: ByteArray,
		oneTime: KeyPair? = oneTimePrekey,
	) = handshake.answer(identity, signedPrekey, oneTime, signedIdentity(theirIdentityKey), theirEphemeralKey)

	// ---- the normal case

	@Test
	fun bothSidesGetTheSameSecret() = runTest {
		val alice = suite.agreement.generateKeyPair()
		val bob = newBob()

		val started = handshake.start(alice, bob.bundle())

		assertEquals(32, started.secret.size)
		assertContentEquals(started.secret, bob.answer(alice.publicKey, started.ephemeralKey))
	}

	@Test
	fun itAlsoWorksWhenTheOneTimePrekeysRanOut() = runTest {
		val alice = suite.agreement.generateKeyPair()
		val bob = newBob()

		val started = handshake.start(alice, bob.bundle(oneTime = null))

		assertContentEquals(started.secret, bob.answer(alice.publicKey, started.ephemeralKey, oneTime = null))
	}

	@Test
	fun answeringMatchesKnownValues() = runTest {
		// computed with another library: fixes the order of the four agreements and the label
		fun pair(byte: Int, publicKey: String) = KeyPair(publicKey.hex(), ByteArray(32) { byte.toByte() })
		val identity = pair(3, "5dfedd3b6bd47f6fa28ee15d969d5bb0ea53774d488bdaf9df1c6e0124b3ef22")
		val signedPrekey = pair(4, "ac01b2209e86354fb853237b5de0f4fab13c7fcbf433a61c019369617fecf10b")
		val oneTimePrekey = pair(5, "50a61409b1ddd0325e9b16b700e719e9772c07000b1bd7786e907c653d20495d")
		val aliceIdentity = signedIdentity("a4e09292b651c278b9772c569f5fa9bb13d906b46ab68c9df9dc2b4409f8a209".hex())
		val aliceEphemeral = "ce8d3ad1ccb633ec7b70c17814a5c76ecd029685050d344745ba05870e587d59".hex()

		assertContentEquals(
			"4276f1a699142fbe8396821eb7775602888ed68a1d55d857c96ea1e193bdb705".hex(),
			handshake.answer(identity, signedPrekey, oneTimePrekey, aliceIdentity, aliceEphemeral),
		)
		assertContentEquals(
			"60a151c458c11e83fb0dfbc9e2f3e434ca8b53596d9c6dc9e5c03e90fe655657".hex(),
			handshake.answer(identity, signedPrekey, null, aliceIdentity, aliceEphemeral),
		)
	}

	// ---- what each key adds

	@Test
	fun everyHandshakeGivesANewSecret() = runTest {
		val alice = suite.agreement.generateKeyPair()
		val bundle = newBob().bundle()
		assertFalse(handshake.start(alice, bundle).secret.contentEquals(handshake.start(alice, bundle).secret))
	}

	@Test
	fun theOneTimePrekeyIsPartOfTheSecret() = runTest {
		val alice = suite.agreement.generateKeyPair()
		val bob = newBob()
		val started = handshake.start(alice, bob.bundle())
		assertFalse(started.secret.contentEquals(bob.answer(alice.publicKey, started.ephemeralKey, oneTime = null)))
	}

	@Test
	fun malloryCannotPretendToBeAlice() = runTest {
		val alice = suite.agreement.generateKeyPair()
		val mallory = suite.agreement.generateKeyPair()
		val bob = newBob()

		// Mallory uses her own key but tells Bob "I'm Alice"
		val started = handshake.start(mallory, bob.bundle())

		assertFalse(started.secret.contentEquals(bob.answer(alice.publicKey, started.ephemeralKey)))
	}

	@Test
	fun bobRefusesAnIdentityThatIsNotProperlySigned() = runTest {
		val bob = newBob()
		val alice = signedIdentity(suite.agreement.generateKeyPair().publicKey)
		val mallory = signedIdentity(suite.agreement.generateKeyPair().publicKey)
		val ephemeralKey = suite.agreement.generateKeyPair().publicKey
		suspend fun answer(theirs: PublicIdentity) =
			handshake.answer(bob.identity, bob.signedPrekey, null, theirs, ephemeralKey)

		answer(alice)       // the honest one works

		assertFailsWith<HandshakeFailed>("Alice's signing key with Mallory's agreement key") {
			answer(PublicIdentity(alice.signingKey, mallory.agreementKey, mallory.agreementSignature))
		}
		assertFailsWith<HandshakeFailed>("Alice's old signature on another key") {
			answer(PublicIdentity(alice.signingKey, mallory.agreementKey, alice.agreementSignature))
		}
	}

	// ---- a server that cheats

	@Test
	fun keysReplacedByTheServerAreRefused() = runTest {
		val alice = suite.agreement.generateKeyPair()
		val bob = newBob()
		val servers = suite.agreement.generateKeyPair().publicKey

		assertFailsWith<HandshakeFailed>("agreement key") { handshake.start(alice, bob.bundle(agreementKey = servers)) }
		assertFailsWith<HandshakeFailed>("signed prekey") { handshake.start(alice, bob.bundle(prekey = servers)) }
	}

	@Test
	fun aSignedKeyCannotBeUsedInAnotherRole() = runTest {
		// both keys are really Bob's and really signed, but the server puts one in the other's place
		val alice = suite.agreement.generateKeyPair()
		val bob = newBob()
		val prekeyAsIdentity = bob.bundle(
			agreementKey = bob.signedPrekey.publicKey,
			agreementSignature = bob.sign(KeyRole.SIGNED_PREKEY, bob.signedPrekey.publicKey),
		)
		val identityAsPrekey = bob.bundle(
			prekey = bob.identity.publicKey,
			prekeySignature = bob.sign(KeyRole.IDENTITY_AGREEMENT, bob.identity.publicKey),
		)
		assertFailsWith<HandshakeFailed> { handshake.start(alice, prekeyAsIdentity) }
		assertFailsWith<HandshakeFailed> { handshake.start(alice, identityAsPrekey) }
	}

	@Test
	fun garbageKeysFailWithOneKindOfError() = runTest {
		val alice = suite.agreement.generateKeyPair()
		val bob = newBob()
		for (size in listOf(0, 5, 32, 100)) {       // 32 zero bytes: right size, but forces a known secret
			val bad = ByteArray(size)
			assertFailsWith<HandshakeFailed>("one-time prekey, $size") { handshake.start(alice, bob.bundle(oneTime = bad)) }
			assertFailsWith<HandshakeFailed>("identity key, $size") { bob.answer(bad, alice.publicKey) }
			assertFailsWith<HandshakeFailed>("ephemeral key, $size") { bob.answer(alice.publicKey, bad) }
		}
	}
}
