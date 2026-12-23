import com.spiritfenix.veil.crypto.Channel
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.DecryptionFailed
import com.spiritfenix.veil.crypto.EncryptedMessage
import com.spiritfenix.veil.crypto.Handshake
import com.spiritfenix.veil.crypto.KeyRole
import com.spiritfenix.veil.crypto.PrekeyBundle
import com.spiritfenix.veil.crypto.PublicIdentity
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.crypto.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.*

/**
 * Step C3b: a conversation. A Session turns the secret of the handshake into four chains
 * (messages and ephemeral, in each direction) and encrypts and decrypts with them.
 */
class SessionTest {
	private val suite = assertNotNull(CipherSuites.byId(1))
	private val secret = ByteArray(32) { it.toByte() }
	private val header = "header".encodeToByteArray()

	private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

	private suspend fun alice() = Session.create(suite, secret, isInitiator = true)
	private suspend fun bob() = Session.create(suite, secret, isInitiator = false)

	private suspend fun Session.send(text: String, channel: Channel = Channel.MESSAGES) =
		encrypt(channel, text.encodeToByteArray(), header)

	private suspend fun Session.read(message: EncryptedMessage, channel: Channel = Channel.MESSAGES) =
		decrypt(channel, message, header).decodeToString()

	@Test
	fun aConversationWorksInBothDirections() = runTest {
		val alice = alice()
		val bob = bob()

		assertEquals("hi", bob.read(alice.send("hi")))
		assertEquals("hello", alice.read(bob.send("hello")))
		assertEquals("how are you?", bob.read(alice.send("how are you?")))
	}

	@Test
	fun eachChannelCountsItsOwnMessagesFromZero() = runTest {
		val alice = alice()
		assertEquals(listOf(0, 1, 2), List(3) { alice.send("m").counter })
		assertEquals(listOf(0, 1), List(2) { alice.send("typing", Channel.EPHEMERAL).counter })
		assertEquals(3, alice.send("m").counter)
	}

	@Test
	fun lostTypingIndicatorsNeverBlockRealMessages() = runTest {
		val alice = alice()
		val bob = bob()
		assertEquals("hi", bob.read(alice.send("hi")))

		repeat(1500) { alice.send("typing", Channel.EPHEMERAL) }      // Bob is offline: all of them are lost

		assertEquals("are you there?", bob.read(alice.send("are you there?")))
	}

	@Test
	fun lateAndRepeatedMessagesAreHandled() = runTest {
		val alice = alice()
		val bob = bob()
		val messages = List(3) { alice.send("m$it") }

		for (n in listOf(2, 0, 1)) assertEquals("m$n", bob.read(messages[n]))
		assertFailsWith<RatchetError.Replay> { bob.read(messages[1]) }
	}

	@Test
	fun aChangedMessageIsRefusedAndTheRealOneStillWorks() = runTest {
		val message = alice().send("hi")
		val bob = bob()

		assertFailsWith<DecryptionFailed>("header") {
			bob.decrypt(Channel.MESSAGES, message, "other".encodeToByteArray())
		}
		assertFailsWith<DecryptionFailed>("counter") { bob.read(EncryptedMessage(1, message.ciphertext)) }
		assertFailsWith<DecryptionFailed>("channel") { bob.read(message, Channel.EPHEMERAL) }

		assertEquals("hi", bob.read(message))
	}

	@Test
	fun theServerCannotSendAliceHerOwnMessageBack() = runTest {
		val alice = alice()
		val message = alice.send("hi")
		assertFailsWith<DecryptionFailed> { alice.read(message) }
	}

	@Test
	fun everyChainMatchesKnownValues() = runTest {
		// "hello", computed with another library: fixes the four labels
		val iv = "000102030405060708090a0b"
		val fromInitiator = mapOf(
			Channel.MESSAGES to "a54ae953fbde03c502fcf3b16bb22954885db9c64b",
			Channel.EPHEMERAL to "c4203fecdaa90b722914611903d7fa1f6b07710428",
		)
		val fromResponder = mapOf(
			Channel.MESSAGES to "c068f36bc251fb598cb7d800341947c91d4bc6994d",
			Channel.EPHEMERAL to "e93ef6d0c24c8a3ffb4cff35d6ebe2ecdbe2c2a8a2",
		)
		val alice = alice()
		val bob = bob()
		for (channel in Channel.entries) {
			val toBob = EncryptedMessage(0, (iv + fromInitiator.getValue(channel)).hex())
			val toAlice = EncryptedMessage(0, (iv + fromResponder.getValue(channel)).hex())
			assertEquals("hello", bob.read(toBob, channel), "initiator, $channel")
			assertEquals("hello", alice.read(toAlice, channel), "responder, $channel")
		}
	}

	@Test
	fun messagesSentAndReadAtTheSameTimeDoNotShareKeys() = runTest {
		val alice = alice()
		val bob = bob()
		withContext(Dispatchers.Default) {
			val messages = List(200) { i -> async { alice.send("m$i") } }.awaitAll()
			assertEquals((0..199).toList(), messages.map { it.counter }.sorted(), "every message needs its own number")

			val texts = messages.map { async { bob.read(it) } }.awaitAll()
			assertEquals(List(200) { "m$it" }, texts)
		}
	}

	@Test
	fun fromTwoStrangersToAReadMessage() = runTest {
		// everything together: Bob's published keys, the handshake, and the first message
		val handshake = Handshake(suite)
		val aliceIdentity = suite.agreement.generateKeyPair()
		val bobSigning = suite.signer.generateKeyPair()
		val bobIdentity = suite.agreement.generateKeyPair()
		val bobPrekey = suite.agreement.generateKeyPair()
		val bobOneTime = suite.agreement.generateKeyPair()
		val bundle = PrekeyBundle(
			identitySigningKey = bobSigning.publicKey,
			identityAgreementKey = bobIdentity.publicKey,
			identityAgreementSignature =
				handshake.signKey(bobSigning.privateKey, KeyRole.IDENTITY_AGREEMENT, bobIdentity.publicKey),
			signedPrekey = bobPrekey.publicKey,
			signedPrekeySignature = handshake.signKey(bobSigning.privateKey, KeyRole.SIGNED_PREKEY, bobPrekey.publicKey),
			oneTimePrekey = bobOneTime.publicKey,
		)

		val started = handshake.start(aliceIdentity, bundle)
		val message = Session.create(suite, started.secret, isInitiator = true).send("hi Bob")

		val aliceSigning = suite.signer.generateKeyPair()
		val alicePublic = PublicIdentity(
			signingKey = aliceSigning.publicKey,
			agreementKey = aliceIdentity.publicKey,
			agreementSignature =
				handshake.signKey(aliceSigning.privateKey, KeyRole.IDENTITY_AGREEMENT, aliceIdentity.publicKey),
		)
		val bobSecret = handshake.answer(bobIdentity, bobPrekey, bobOneTime, alicePublic, started.ephemeralKey)
		assertEquals("hi Bob", Session.create(suite, bobSecret, isInitiator = false).read(message))
	}
}
