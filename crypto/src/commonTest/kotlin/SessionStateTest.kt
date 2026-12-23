import com.spiritfenix.veil.crypto.Channel
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.EncryptedMessage
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.crypto.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.*

/**
 * Step C6b, part 2: a whole conversation can be saved and restored.
 * It continues exactly where it stopped, in both directions and on both channels.
 */
class SessionStateTest {
	private val suite = assertNotNull(CipherSuites.byId(1))
	private val secret = ByteArray(32) { it.toByte() }
	private val header = "header".encodeToByteArray()

	private suspend fun alice() = Session.create(suite, secret, isInitiator = true)
	private suspend fun bob() = Session.create(suite, secret, isInitiator = false)

	/** What closing and opening the app looks like. */
	private suspend fun Session.restarted() = Session.restore(suite, snapshot())

	private suspend fun Session.send(text: String, channel: Channel = Channel.MESSAGES) =
		encrypt(channel, text.encodeToByteArray(), header)

	private suspend fun Session.read(message: EncryptedMessage, channel: Channel = Channel.MESSAGES) =
		decrypt(channel, message, header).decodeToString()

	@Test
	fun aConversationContinuesAfterBothSidesRestart() = runTest {
		val alice = alice()
		val bob = bob()
		for (channel in Channel.entries) {
			assertEquals("to Bob", bob.read(alice.send("to Bob", channel), channel))
			assertEquals("to Alice", alice.read(bob.send("to Alice", channel), channel))
		}
		alice.send("lost")      // now the two message chains have different counters

		val alice2 = alice.restarted()
		val bob2 = bob.restarted()

		assertEquals(2, alice2.snapshot().sending.getValue(Channel.MESSAGES).counter)
		assertEquals(1, alice2.snapshot().sending.getValue(Channel.EPHEMERAL).counter)
		for (channel in Channel.entries) {
			assertEquals("still here", bob2.read(alice2.send("still here", channel), channel), "to Bob, $channel")
			assertEquals("me too", alice2.read(bob2.send("me too", channel), channel), "to Alice, $channel")
		}
	}

	@Test
	fun lateMessagesAreStillReadAfterARestart() = runTest {
		val alice = alice()
		val bob = bob()
		val messages = List(4) { alice.send("m$it") }
		assertEquals("m2", bob.read(messages[2]))

		val restored = bob.restarted()

		for (n in listOf(1, 3, 0)) assertEquals("m$n", restored.read(messages[n]))
	}

	@Test
	fun aMessageReadBeforeTheRestartIsNotAcceptedAgain() = runTest {
		val message = alice().send("hi")
		val bob = bob()
		assertEquals("hi", bob.read(message))

		val restored = bob.restarted()

		assertFailsWith<RatchetError.Replay> { restored.read(message) }
	}

	@Test
	fun aSnapshotDoesNotChangeWhenTheConversationMovesOn() = runTest {
		val alice = alice()
		alice.send("first")
		val snapshot = alice.snapshot()
		alice.send("second")

		val message = Session.restore(suite, snapshot).send("second, again")

		assertEquals(1, message.counter)
		assertEquals("second, again", bob().read(message))
	}

	@Test
	fun aSnapshotTakenWhileSendingIsNeverHalfDone() = runTest {
		val count = 1000
		// the chain key that belongs to each counter, from a session used by one coroutine only
		val reference = alice()
		val chainKeys = List(count + 1) {
			reference.snapshot().sending.getValue(Channel.MESSAGES).chainKey.also { reference.send("m") }
		}

		val alice = alice()
		var halfDone = 0
		withContext(Dispatchers.Default) {
			val sender = launch { repeat(count) { alice.send("m") } }
			while (sender.isActive) {
				val state = alice.snapshot().sending.getValue(Channel.MESSAGES)
				if (!state.chainKey.contentEquals(chainKeys[state.counter])) halfDone++
				yield()
			}
		}
		assertEquals(0, halfDone, "snapshots whose key and counter do not belong together")
	}
}
