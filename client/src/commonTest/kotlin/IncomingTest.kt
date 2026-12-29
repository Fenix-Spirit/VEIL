import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.conversation.Incoming
import com.spiritfenix.veil.client.conversation.InvalidPadding
import com.spiritfenix.veil.client.conversation.Messenger
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.conversation.open
import com.spiritfenix.veil.client.toBase64
import com.spiritfenix.veil.client.conversation.toState
import com.spiritfenix.veil.crypto.Channel
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.Session
import com.spiritfenix.veil.crypto.SessionState
import com.spiritfenix.veil.protocol.MESSAGE_FORMAT_VERSION
import com.spiritfenix.veil.protocol.MessageDeliver
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** Step C12a: what a delivery from the server turns into. Nothing here uses the network. */
class IncomingTest {
	private val alice = "alice@server"

	private fun Payload.delivered(ephemeral: Boolean = false) =
		MessageDeliver(id = "m1", from = alice, timestampMillis = 1000, payload = this, ephemeral = ephemeral)

	/** Alice's side of a new conversation with the owner of these keys. */
	private suspend fun OwnKeys.aliceStarts(): Conversation = Conversation.start(newOwnKeys(), asFetchedBundle())

	/** For the tests that don't look at the history. */
	private suspend fun Messenger.open(delivery: MessageDeliver): Incoming = open(delivery, emptyHistory())

	// ---- messages that can be read

	@Test
	fun aGoodMessageGivesItsBytes() = runTest {
		val bob = newOwnKeys()

		val incoming = messengerWith(bob).open(bob.aliceStarts().sendText("hi Bob").delivered())

		assertEquals("hi Bob", assertIs<Incoming.Message>(incoming).plaintext.decodeToString())
	}

	@Test
	fun anEphemeralMessageUsesItsOwnChain() = runTest {
		val bob = newOwnKeys()
		val typing = bob.aliceStarts().encrypt("typing".encodeToByteArray(), ephemeral = true)

		val incoming = messengerWith(bob).open(typing.delivered(ephemeral = true))

		assertEquals("typing", assertIs<Incoming.Message>(incoming).plaintext.decodeToString())
	}

	@Test
	fun theSameMessageAgainWasAlreadyRead() = runTest {
		val bob = newOwnKeys()
		val messenger = messengerWith(bob)
		val delivery = bob.aliceStarts().sendText("hi Bob").delivered()
		assertIs<Incoming.Message>(messenger.open(delivery))

		assertIs<Incoming.AlreadyRead>(messenger.open(delivery))
	}

	// ---- messages that can never be read

	@Test
	fun aDamagedMessageIsUnreadable() = runTest {
		val bob = newOwnKeys()

		assertIs<Incoming.Unreadable>(messengerWith(bob).open(bob.aliceStarts().sendText("hi").damaged().delivered()))
	}

	@Test
	fun aStrangerWithoutAHandshakeIsUnreadable() = runTest {
		val bob = newOwnKeys()
		val first = bob.aliceStarts().sendText("hi")
		val withoutStart = first.copy(hdr = first.hdr.copy(start = null))

		assertIs<Incoming.Unreadable>(messengerWith(bob).open(withoutStart.delivered()))
	}

	@Test
	fun aNumberFarAheadIsUnreadable() = runTest {
		val bob = newOwnKeys()
		val first = bob.aliceStarts().sendText("hi")
		val farAhead = first.copy(hdr = first.hdr.copy(n = 5000))

		assertIs<Incoming.Unreadable>(messengerWith(bob).open(farAhead.delivered()))
	}

	@Test
	fun wrongPaddingIsUnreadable() = runTest {
		// Encrypted with the right key, but by an app with a bug
		val bob = newOwnKeys()
		val payload = bob.aliceStarts().sendWithoutPadding("hi")
		assertFailsWith<InvalidPadding> { messengerWith(bob).receive(alice, payload) }

		assertIs<Incoming.Unreadable>(messengerWith(bob).open(payload.delivered()))
	}

	// ---- everything else

	@Test
	fun aSuiteWeDoNotKnowNeedsAnUpdate() = runTest {
		val bob = newOwnKeys()
		val first = bob.aliceStarts().sendText("hi")
		val fromTheFuture = first.copy(hdr = first.hdr.copy(suite = 99))

		assertIs<Incoming.NeedsUpdate>(messengerWith(bob).open(fromTheFuture.delivered()))
	}

	@Test
	fun aDiskProblemIsNotAnUnreadableMessage() = runTest {
		// The message is good and can be read later, so nobody may think that it is lost
		val bob = newOwnKeys()
		val messenger = messengerWith(bob) { CrashingVault(it, allowedPuts = 0) }

		assertFailsWith<IllegalStateException> { messenger.open(bob.aliceStarts().sendText("hi").delivered()) }
	}

	// ---- step C16b, part 3: what goes into the history

	@Test
	fun aGoodMessageGoesIntoTheHistory() = runTest {
		val bob = newOwnKeys()
		val history = emptyHistory()

		messengerWith(bob).open(bob.aliceStarts().sendText("hi Bob").delivered(), history)

		val expected = StoredMessage(id = "m1", fromMe = false, timestampMillis = 1000, text = "hi Bob")
		assertEquals(listOf(expected), history.latest(alice, 50))
	}

	@Test
	fun anUnreadableMessageGoesIntoTheHistoryWithoutAText() = runTest {
		val bob = newOwnKeys()
		val history = emptyHistory()
		val messenger = messengerWith(bob)
		val broken = bob.aliceStarts().sendText("hi").damaged().delivered()

		// twice, because the first ack may get lost
		repeat(2) { assertIs<Incoming.Unreadable>(messenger.open(broken, history)) }

		val expected = StoredMessage(id = "m1", fromMe = false, timestampMillis = 1000, text = null)
		assertEquals(listOf(expected), history.latest(alice, 50))
	}

	@Test
	fun ephemeralMessagesAreNeverSaved() = runTest {
		val bob = newOwnKeys()
		val history = emptyHistory()
		val messenger = messengerWith(bob)
		val typing = bob.aliceStarts().encrypt("typing".encodeToByteArray(), ephemeral = true)

		assertIs<Incoming.Unreadable>(messenger.open(typing.damaged().delivered(ephemeral = true), history))
		assertIs<Incoming.Message>(messenger.open(typing.delivered(ephemeral = true), history))

		assertEquals(emptyList(), history.latest(alice, 50))
	}

	@Test
	fun aMessageForANewerAppIsNotSavedYet() = runTest {
		// the server keeps it, and after the update it can be read normally
		val bob = newOwnKeys()
		val history = emptyHistory()
		val first = bob.aliceStarts().sendText("hi")

		messengerWith(bob).open(first.copy(hdr = first.hdr.copy(suite = 99)).delivered(), history)

		assertEquals(emptyList(), history.latest(alice, 50))
	}

	@Test
	fun aFullDiskWhileSavingTheTextLosesNothing() = runTest {
		val bob = newOwnKeys()
		val messenger = messengerWith(bob)
		val delivery = bob.aliceStarts().sendText("hi Bob").delivered()
		val fullHistory = HistoryStore(CrashingVault(FakeDisk().openVault(), allowedPuts = 0))

		assertFailsWith<IllegalStateException> { messenger.open(delivery, fullHistory) }

		assertIs<Incoming.Message>(messenger.open(delivery, emptyHistory()))
	}

	/** Does what [Conversation.encrypt] does, but forgets the padding. */
	private suspend fun Conversation.sendWithoutPadding(text: String): Payload {
		val saved = toSaved()
		val start = assertNotNull(saved.start)
		val state = SessionState(
			sending = saved.sending.mapValues { it.value.toState() },
			receiving = saved.receiving.mapValues { it.value.toState() },
		)
		val session = Session.restore(assertNotNull(CipherSuites.byId(saved.suiteId)), state)
		val associatedData = listOf(
			saved.identities, MESSAGE_FORMAT_VERSION, saved.suiteId,
			start.ik, start.sk, start.sig, start.ek, start.spk, start.opk,
		).joinToString("|")
		val message = session.encrypt(Channel.MESSAGES, text.encodeToByteArray(), associatedData.encodeToByteArray())
		return Payload(
			PayloadHeader(n = message.counter, suite = saved.suiteId, start = start),
			ct = message.ciphertext.toBase64(),
		)
	}
}
