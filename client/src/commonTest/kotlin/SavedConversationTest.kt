import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.client.conversation.SavedConversation
import com.spiritfenix.veil.client.conversation.UnsupportedMessage
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Step C6c, part 1: a conversation can be written as text and read back.
 * Saving it on the disk comes in part 2.
 */
class SavedConversationTest {
	private val suite = assertNotNull(CipherSuites.byId(1))

	private suspend fun newKeys() = OwnKeys.generate(suite, oneTimePrekeyCount = 1)

	private fun OwnKeys.fetched(): FetchedKeyBundle {
		val bundle = toKeyBundle()
		return FetchedKeyBundle(
			handle = "bob@server",
			identitySigningKey = bundle.identitySigningKey,
			identityAgreementKey = bundle.identityAgreementKey,
			identityAgreementSignature = bundle.identityAgreementSignature,
			signedPrekey = bundle.signedPrekey,
			oneTimePrekey = bundle.oneTimePrekeys.first(),
			suite = bundle.suite,
		)
	}

	private suspend fun Conversation.asText(): String = ProtocolJson.encodeToString(toSaved())
	private fun fromText(text: String) = Conversation.restore(ProtocolJson.decodeFromString<SavedConversation>(text))

	/** What closing and opening the app looks like. */
	private suspend fun Conversation.restarted() = fromText(asText())

	private suspend fun Conversation.send(text: String, ephemeral: Boolean = false) =
		encrypt(text.encodeToByteArray(), ephemeral)

	private suspend fun Conversation.read(payload: Payload, ephemeral: Boolean = false) =
		decrypt(payload, ephemeral).decodeToString()

	@Test
	fun aConversationContinuesAfterBothSidesRestart() = runTest {
		val bobKeys = newKeys()
		val alice = Conversation.start(newKeys(), bobKeys.fetched())
		val first = alice.send("hi Bob")
		val bob = Conversation.answer(bobKeys, first.hdr)
		assertEquals("hi Bob", bob.read(first))
		assertEquals("hi Alice", alice.read(bob.send("hi Alice")))

		val alice2 = alice.restarted()
		val bob2 = bob.restarted()

		assertEquals("still here", bob2.read(alice2.send("still here")))
		assertEquals("me too", alice2.read(bob2.send("me too")))
		assertEquals("typing", bob2.read(alice2.send("typing", ephemeral = true), ephemeral = true))
		assertEquals("typing", alice2.read(bob2.send("typing", ephemeral = true), ephemeral = true))
	}

	@Test
	fun theHandshakeIsStillSentAfterARestartUntilTheFirstReply() = runTest {
		val bobKeys = newKeys()
		val alice = Conversation.start(newKeys(), bobKeys.fetched())
		val lost = alice.send("lost")

		val alice2 = alice.restarted()
		val message = alice2.send("are you there?")
		assertNotNull(message.hdr.start, "Bob has not answered yet, so he may still need it")
		assertEquals(lost.hdr.start, message.hdr.start)

		val bob = Conversation.answer(bobKeys, message.hdr)
		assertEquals("are you there?", bob.read(message))
		alice2.read(bob.send("yes"))
		assertNull(alice2.restarted().send("good").hdr.start, "Bob answered, so he has it")
	}

	@Test
	fun lateMessagesAreReadAndRepeatedOnesRefusedAfterARestart() = runTest {
		val bobKeys = newKeys()
		val alice = Conversation.start(newKeys(), bobKeys.fetched())
		val messages = List(4) { alice.send("m$it") }
		val bob = Conversation.answer(bobKeys, messages[2].hdr)
		assertEquals("m2", bob.read(messages[2]))

		val restored = bob.restarted()

		assertFailsWith<RatchetError.Replay> { restored.read(messages[2]) }
		for (n in listOf(1, 3, 0)) assertEquals("m$n", restored.read(messages[n]))
	}

	@Test
	fun formatsAndSuitesFromANewerVersionAreRefused() = runTest {
		val text = Conversation.start(newKeys(), newKeys().fetched()).asText()
		assertTrue("\"v\":1" in text, "the saved data must say which format it uses")
		assertTrue("\"suiteId\":1" in text, "the saved data must say which suite it uses")
		fromText(text)      // the good case works

		assertFailsWith<IllegalStateException> { fromText(text.replace("\"v\":1", "\"v\":2")) }
		assertFailsWith<UnsupportedMessage> { fromText(text.replace("\"suiteId\":1", "\"suiteId\":99")) }
	}
}
