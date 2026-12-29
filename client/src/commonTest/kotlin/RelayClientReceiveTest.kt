import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.conversation.Incoming
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.client.relay.RelayClient
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.protocol.Ack
import com.spiritfenix.veil.protocol.ClientFrame
import com.spiritfenix.veil.protocol.MessageAccepted
import com.spiritfenix.veil.protocol.MessageDeliver
import com.spiritfenix.veil.protocol.MessageExpired
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.storage.vault.KeyVault
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Step C12b: the loop that receives, shows and then acks.
 * Every test puts all the frames in the connection, closes it, and lets the loop run until the end.
 */
class RelayClientReceiveTest {
	private val session = FakeWebSocketSession()
	private val shown = mutableListOf<Incoming>()

	private suspend fun clientOf(keys: OwnKeys, wrap: (KeyVault) -> KeyVault = { it }) =
		RelayClient(RelayConnection(session), messengerWith(keys, wrap), emptyHistory()) { _, incoming -> shown += incoming }

	private suspend fun OwnKeys.aliceStarts(): Conversation = Conversation.start(newOwnKeys(), asFetchedBundle())

	private fun Payload.delivered(id: String, ephemeral: Boolean = false) =
		MessageDeliver(id = id, from = "alice@server", timestampMillis = 1000, payload = this, ephemeral = ephemeral)

	/** Everything that the client sent. */
	private suspend fun sentFrames(): List<ClientFrame> {
		session.outgoing.close()
		val frames = mutableListOf<ClientFrame>()
		for (frame in session.outgoing) {
			frames += ProtocolJson.decodeFromString(ClientFrame.serializer(), (frame as Frame.Text).readText())
		}
		return frames
	}

	private fun Incoming.text() = assertIs<Incoming.Message>(this).plaintext.decodeToString()

	@Test
	fun aMessageIsShownAndAcked() = runTest {
		val bob = newOwnKeys()
		session.serverSends(bob.aliceStarts().sendText("hi Bob").delivered("m1"))
		session.incoming.close()

		clientOf(bob).run()

		assertEquals(listOf("hi Bob"), shown.map { it.text() })
		assertEquals(listOf<ClientFrame>(Ack("m1")), sentFrames())
	}

	@Test
	fun theAckIsSentOnlyAfterShowing() = runTest {
		val bob = newOwnKeys()
		session.serverSends(bob.aliceStarts().sendText("hi Bob").delivered("m1"))
		session.incoming.close()
		var nothingSentYet = false
		val client = RelayClient(RelayConnection(session), messengerWith(bob), emptyHistory()) { _, _ ->
			nothingSentYet = session.outgoing.isEmpty
		}

		client.run()

		assertTrue(nothingSentYet, "the server may only delete a message that was already shown")
		assertEquals(listOf<ClientFrame>(Ack("m1")), sentFrames())
	}

	@Test
	fun theCallerLearnsWhoSentIt() = runTest {
		val bob = newOwnKeys()
		session.serverSends(bob.aliceStarts().sendText("hi Bob").delivered("m1"))
		session.incoming.close()
		val senders = mutableListOf<String>()

		RelayClient(RelayConnection(session), messengerWith(bob), emptyHistory()) { delivery, _ -> senders += delivery.from }.run()

		assertEquals(listOf("alice@server"), senders)
	}

	@Test
	fun aMessageIsInTheHistoryBeforeItIsShown() = runTest {
		val bob = newOwnKeys()
		session.serverSends(bob.aliceStarts().sendText("hi Bob").delivered("m1"))
		session.incoming.close()
		val history = emptyHistory()
		var savedWhenShown: List<String?>? = null

		RelayClient(RelayConnection(session), messengerWith(bob), history) { delivery, _ ->
			savedWhenShown = history.latest(delivery.from, 50).map { it.text }
		}.run()

		assertEquals<List<String?>?>(listOf("hi Bob"), savedWhenShown)
	}

	@Test
	fun aRepeatedMessageIsAckedAgainButShownOnce() = runTest {
		val bob = newOwnKeys()
		val delivery = bob.aliceStarts().sendText("only once").delivered("m1")
		session.serverSends(delivery)
		session.serverSends(delivery)
		session.incoming.close()

		clientOf(bob).run()

		assertEquals(listOf("only once"), shown.map { it.text() })
		assertEquals(listOf<ClientFrame>(Ack("m1"), Ack("m1")), sentFrames())
	}

	@Test
	fun anUnreadableMessageIsShownAndAckedAndTheNextOneStillWorks() = runTest {
		val bob = newOwnKeys()
		val alice = bob.aliceStarts()
		session.serverSends(alice.sendText("broken").damaged().delivered("m1"))
		session.serverSends(alice.sendText("fine").delivered("m2"))
		session.incoming.close()

		clientOf(bob).run()

		assertEquals(2, shown.size)
		assertIs<Incoming.Unreadable>(shown[0])
		assertEquals("fine", shown[1].text())
		assertEquals(listOf<ClientFrame>(Ack("m1"), Ack("m2")), sentFrames())
	}

	@Test
	fun aMessageForANewerAppStaysOnTheServer() = runTest {
		val bob = newOwnKeys()
		val first = bob.aliceStarts().sendText("hi")
		session.serverSends(first.copy(hdr = first.hdr.copy(suite = 99)).delivered("m1"))
		session.incoming.close()

		clientOf(bob).run()

		assertIs<Incoming.NeedsUpdate>(shown.single())
		assertEquals(emptyList(), sentFrames())
	}

	@Test
	fun anEphemeralMessageNeedsNoAck() = runTest {
		// The server never stored it, so there is nothing to delete
		val bob = newOwnKeys()
		val typing = bob.aliceStarts().encrypt("typing".encodeToByteArray(), ephemeral = true)
		session.serverSends(typing.delivered("m1", ephemeral = true))
		session.incoming.close()

		clientOf(bob).run()

		assertEquals(listOf("typing"), shown.map { it.text() })
		assertEquals(emptyList(), sentFrames())
	}

	@Test
	fun aDiskProblemStopsTheLoopWithoutAnAck() = runTest {
		val bob = newOwnKeys()
		session.serverSends(bob.aliceStarts().sendText("hi").delivered("m1"))
		session.incoming.close()
		val client = clientOf(bob) { CrashingVault(it, allowedPuts = 0) }

		assertFailsWith<IllegalStateException> { client.run() }

		assertEquals(emptyList(), shown)
		assertEquals(emptyList(), sentFrames())
	}

	@Test
	fun anExpiredMessageDoesNotStopTheLoop() = runTest {
		// The server sends this during its hourly cleanup, in the middle of a normal connection
		val bob = newOwnKeys()
		session.serverSends(MessageExpired("an old message"))
		session.serverSends(bob.aliceStarts().sendText("hi Bob").delivered("m1"))
		session.incoming.close()

		clientOf(bob).run()

		assertEquals(listOf("hi Bob"), shown.map { it.text() })
	}

	@Test
	fun otherFramesDoNotStopTheLoop() = runTest {
		val bob = newOwnKeys()
		session.serverSends(MessageAccepted("something else"))
		session.serverSends(bob.aliceStarts().sendText("hi Bob").delivered("m1"))
		session.incoming.close()

		clientOf(bob).run()

		assertEquals(listOf("hi Bob"), shown.map { it.text() })
	}
}
