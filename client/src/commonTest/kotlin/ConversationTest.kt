import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.client.conversation.UnsupportedMessage
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.DecryptionFailed
import com.spiritfenix.veil.crypto.HandshakeFailed
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C5c: a conversation as the app sees it. Bytes go in, a Payload for the server comes out, and back.
 * Every payload in these tests travels as JSON, like it does through the real server.
 */
class ConversationTest {
	private val suite = assertNotNull(CipherSuites.byId(1))

	private suspend fun newKeys() = OwnKeys.generate(suite, oneTimePrekeyCount = 3)

	/** What GET /v1/keys/{handle} answers for these keys. */
	private fun OwnKeys.fetched(withOneTimePrekey: Boolean = true): FetchedKeyBundle {
		val bundle = toKeyBundle()
		return FetchedKeyBundle(
			handle = "bob@server",
			identitySigningKey = bundle.identitySigningKey,
			identityAgreementKey = bundle.identityAgreementKey,
			identityAgreementSignature = bundle.identityAgreementSignature,
			signedPrekey = bundle.signedPrekey,
			oneTimePrekey = if (withOneTimePrekey) bundle.oneTimePrekeys.last() else null,
			suite = bundle.suite,
		)
	}

	private suspend fun Conversation.send(text: String, ephemeral: Boolean = false): Payload {
		val payload = encrypt(text.encodeToByteArray(), ephemeral)
		return ProtocolJson.decodeFromString(ProtocolJson.encodeToString(payload))
	}

	private suspend fun Conversation.read(payload: Payload, ephemeral: Boolean = false) =
		decrypt(payload, ephemeral).decodeToString()

	private fun Payload.withHeader(change: PayloadHeader.() -> PayloadHeader) = copy(hdr = hdr.change())

	// ---- the normal case

	@Test
	fun aliceWritesFirstAndBobAnswers() = runTest {
		val aliceKeys = newKeys()
		val bobKeys = newKeys()

		val alice = Conversation.start(aliceKeys, bobKeys.fetched())
		val first = alice.send("hi Bob")

		val bob = Conversation.answer(bobKeys, first.hdr)
		assertEquals("hi Bob", bob.read(first))
		assertEquals("hi Alice", alice.read(bob.send("hi Alice")))
		assertEquals("how are you?", bob.read(alice.send("how are you?")))
	}

	@Test
	fun itAlsoWorksWithoutAOneTimePrekey() = runTest {
		val bobKeys = newKeys()
		val first = Conversation.start(newKeys(), bobKeys.fetched(withOneTimePrekey = false)).send("hi")

		assertNull(assertNotNull(first.hdr.start).opk)
		assertEquals("hi", Conversation.answer(bobKeys, first.hdr).read(first))
	}

	@Test
	fun theHandshakeIsSentUntilTheFirstReply() = runTest {
		val bobKeys = newKeys()
		val alice = Conversation.start(newKeys(), bobKeys.fetched())
		val messages = List(2) { alice.send("m$it") }
		for (message in messages) assertNotNull(message.hdr.start)

		val bob = Conversation.answer(bobKeys, messages[0].hdr)
		val reply = bob.send("hi")
		assertNull(reply.hdr.start, "only the one who started sends it")

		alice.read(reply)
		assertNull(alice.send("m2").hdr.start, "Bob answered, so he has it")
	}

	@Test
	fun theSecondMessageCanArriveFirst() = runTest {
		val bobKeys = newKeys()
		val alice = Conversation.start(newKeys(), bobKeys.fetched())
		val messages = List(2) { alice.send("m$it") }

		val bob = Conversation.answer(bobKeys, messages[1].hdr)
		assertEquals("m1", bob.read(messages[1]))
		assertEquals("m0", bob.read(messages[0]))
	}

	@Test
	fun typingIndicatorsUseTheirOwnChain() = runTest {
		val bobKeys = newKeys()
		val alice = Conversation.start(newKeys(), bobKeys.fetched())
		val message = alice.send("hi")
		val typing = alice.send("typing", ephemeral = true)
		assertEquals(0, typing.hdr.n)

		val bob = Conversation.answer(bobKeys, message.hdr)
		assertFailsWith<DecryptionFailed>("the server changed the flag") { bob.read(message, ephemeral = true) }
		assertEquals("typing", bob.read(typing, ephemeral = true))
		assertEquals("hi", bob.read(message))
	}

	@Test
	fun shortTextsHaveTheSameLengthOnTheWire() = runTest {
		val alice = Conversation.start(newKeys(), newKeys().fetched())
		assertEquals(alice.send("no").ct.length, alice.send("yes").ct.length)
	}

	// ---- a server that cheats

	@Test
	fun nothingInTheHeaderCanBeChanged() = runTest {
		val bobKeys = newKeys()
		val message = Conversation.start(newKeys(), bobKeys.fetched()).send("hi")
		val other = assertNotNull(Conversation.start(newKeys(), bobKeys.fetched()).send("x").hdr.start)
		val bob = Conversation.answer(bobKeys, message.hdr)

		val changed = mapOf(
			"n" to message.withHeader { copy(n = 1) },
			"no start" to message.withHeader { copy(start = null) },
			"ik" to message.withHeader { copy(start = start?.copy(ik = other.ik)) },
			"sk" to message.withHeader { copy(start = start?.copy(sk = other.sk)) },
			"sig" to message.withHeader { copy(start = start?.copy(sig = other.sig)) },
			"ek" to message.withHeader { copy(start = start?.copy(ek = other.ek)) },
			"spk" to message.withHeader { copy(start = start?.copy(spk = 2)) },
			"opk" to message.withHeader { copy(start = start?.copy(opk = null)) },
		)
		for ((name, payload) in changed) assertFailsWith<DecryptionFailed>(name) { bob.read(payload) }

		assertEquals("hi", bob.read(message), "the real message still works")
	}

	@Test
	fun someoneElseCannotReadTheMessage() = runTest {
		val message = Conversation.start(newKeys(), newKeys().fetched()).send("hi Bob")
		val carol = Conversation.answer(newKeys(), message.hdr)       // same prekey ids, other keys
		assertFailsWith<DecryptionFailed> { carol.read(message) }
	}

	@Test
	fun unknownPrekeysAndMissingHandshakesAreRefused() = runTest {
		val bobKeys = newKeys()
		val header = Conversation.start(newKeys(), bobKeys.fetched()).send("hi").hdr

		assertFailsWith<HandshakeFailed>("no start") { Conversation.answer(bobKeys, header.copy(start = null)) }
		assertFailsWith<HandshakeFailed>("signed prekey") {
			Conversation.answer(bobKeys, header.copy(start = header.start?.copy(spk = 99)))
		}
		assertFailsWith<HandshakeFailed>("one-time prekey") {
			Conversation.answer(bobKeys, header.copy(start = header.start?.copy(opk = 99)))
		}
	}

	@Test
	fun textThatIsNotBase64IsRefusedLikeAnyOtherGarbage() = runTest {
		val bobKeys = newKeys()
		assertFailsWith<HandshakeFailed> {
			Conversation.start(newKeys(), bobKeys.fetched().copy(identityAgreementKey = "not base64!"))
		}

		val message = Conversation.start(newKeys(), bobKeys.fetched()).send("hi")
		assertFailsWith<HandshakeFailed> {
			Conversation.answer(bobKeys, message.hdr.copy(start = message.hdr.start?.copy(ek = "not base64!")))
		}
		val bob = Conversation.answer(bobKeys, message.hdr)
		assertFailsWith<DecryptionFailed> { bob.read(message.copy(ct = "not base64!")) }
	}

	@Test
	fun unknownSuitesAndVersionsAskForANewerApp() = runTest {
		val bobKeys = newKeys()
		assertFailsWith<UnsupportedMessage>("bundle") {
			Conversation.start(newKeys(), bobKeys.fetched().copy(suite = 99))
		}

		val message = Conversation.start(newKeys(), bobKeys.fetched()).send("hi")
		val bob = Conversation.answer(bobKeys, message.hdr)
		for (payload in listOf(message.withHeader { copy(suite = 99) }, message.withHeader { copy(v = 2) })) {
			assertFailsWith<UnsupportedMessage>("answer ${payload.hdr}") { Conversation.answer(bobKeys, payload.hdr) }
			assertFailsWith<UnsupportedMessage>("read ${payload.hdr}") { bob.read(payload) }
		}
	}
}
