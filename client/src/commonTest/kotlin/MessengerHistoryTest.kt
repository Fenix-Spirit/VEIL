import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.conversation.ConversationStore
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.conversation.Messenger
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Step C16b, part 2: the caller can keep the text BEFORE the conversation is saved.
 * After the conversation is saved, the key of that message is gone and it can never be decrypted again.
 */
class MessengerHistoryTest {
	private val alice = "alice@server"
	private val bobsDisk = FakeDisk()

	/** Gives Bob his keys and returns Alice's first message to him. */
	private suspend fun aliceWritesToBob(text: String): Payload {
		val bobsKeys = newOwnKeys()
		KeyStore(bobsDisk.openVault()).saveOwnKeys(bobsKeys)
		return Conversation.start(newOwnKeys(), bobsKeys.asFetchedBundle()).sendText(text)
	}

	/** Calling it again is a restart. */
	private suspend fun startBobsApp(wrap: (KeyVault) -> KeyVault = { it }): Messenger {
		val vault = wrap(bobsDisk.openVault())
		return Messenger(KeyStore(vault), ConversationStore(vault))
	}

	@Test
	fun theTextIsGivenBeforeTheConversationIsSaved() = runTest {
		val message = aliceWritesToBob("hi Bob")
		var kept: String? = null
		var conversationWasSaved: Boolean? = null

		val returned = startBobsApp().receive(alice, message) { plaintext ->
			kept = plaintext.decodeToString()
			conversationWasSaved = ConversationStore(bobsDisk.openVault()).list().isNotEmpty()
		}

		assertEquals("hi Bob", kept)
		assertEquals(false, conversationWasSaved, "a crash here would lose the text")
		assertEquals("hi Bob", returned?.decodeToString())
		assertTrue(ConversationStore(bobsDisk.openVault()).list().isNotEmpty(), "it must be saved in the end")
	}

	@Test
	fun ifTheTextCannotBeKeptTheMessageCanBeReadLater() = runTest {
		val message = aliceWritesToBob("hi Bob")

		assertFailsWith<IllegalStateException> {
			startBobsApp().receive(alice, message) { error("the disk is full") }
		}

		assertEquals("hi Bob", startBobsApp().receive(alice, message)?.decodeToString())
	}

	@Test
	fun aCrashBetweenTheTextAndTheConversationLosesNothing() = runTest {
		val message = aliceWritesToBob("hi Bob")
		val history = HistoryStore(bobsDisk.openVault())
		suspend fun keep(plaintext: ByteArray) =
			history.append(alice, StoredMessage("m1", fromMe = false, timestampMillis = 1_000, text = plaintext.decodeToString()))

		// the text is saved, and then the app crashes while it saves the conversation
		val crashing = startBobsApp { CrashingVault(it, allowedPuts = 0) }
		assertFailsWith<IllegalStateException> { crashing.receive(alice, message) { keep(it) } }

		// the server never got an ack, so it delivers the message again
		startBobsApp().receive(alice, message) { keep(it) }

		assertEquals(listOf<String?>("hi Bob"), history.latest(alice, 50).map { it.text })
	}

	@Test
	fun aMessageThatWasAlreadyReadIsNotGivenAgain() = runTest {
		val message = aliceWritesToBob("hi Bob")
		startBobsApp().receive(alice, message)
		var given = 0

		assertNull(startBobsApp().receive(alice, message) { given++ })

		assertEquals(0, given)
	}

	@Test
	fun aMessageThatCannotBeDecryptedIsNotGiven() = runTest {
		val message = aliceWritesToBob("hi Bob").damaged()
		var given = 0

		assertFails { startBobsApp().receive(alice, message) { given++ } }

		assertEquals(0, given)
	}
}
