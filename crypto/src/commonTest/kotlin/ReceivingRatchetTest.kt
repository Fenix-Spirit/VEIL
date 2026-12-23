import com.spiritfenix.veil.crypto.HashRatchet
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.crypto.ReceivingRatchet
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

/**
 * The receiving side of the ratchet. Messages can be late, missing or forged:
 * - a message ahead of the expected one is accepted, and the keys in between are kept
 * - each key works once
 * - nothing changes unless the message really decrypts
 */
class ReceivingRatchetTest {
	private val root = ByteArray(32) { it.toByte() }

	/** The keys the sender used for messages 0, 1, 2... */
	private suspend fun senderKeys(count: Int): List<ByteArray> {
		val sender = HashRatchet(root)
		return List(count) { sender.next() }
	}

	/** Receives [counter] and returns the key it was given, as if decryption succeeded. */
	private suspend fun ReceivingRatchet.keyOf(counter: Int): ByteArray = receive(counter) { it.copyOf() }

	@Test
	fun messagesInOrderGetTheSendersKeys() = runTest {
		val keys = senderKeys(5)
		val receiver = ReceivingRatchet(root)
		for (n in 0..4) assertContentEquals(keys[n], receiver.keyOf(n), "message $n")
	}

	@Test
	fun lateMessagesStillWorkInAnyOrder() = runTest {
		val keys = senderKeys(6)
		val receiver = ReceivingRatchet(root)
		for (n in listOf(3, 0, 5, 2, 1, 4)) assertContentEquals(keys[n], receiver.keyOf(n), "message $n")
	}

	@Test
	fun everyMessageIsAcceptedOnlyOnce() = runTest {
		val receiver = ReceivingRatchet(root)
		receiver.keyOf(0)
		receiver.keyOf(3)
		receiver.keyOf(1)       // late, uses a kept key

		for (n in listOf(0, 1, 3, -1)) {
			assertFailsWith<RatchetError.Replay>("message $n") { receiver.keyOf(n) }
		}
	}

	@Test
	fun aForgedMessageDoesNotUseUpTheRealOne() = runTest {
		val keys = senderKeys(5)
		val receiver = ReceivingRatchet(root)

		// the server sends garbage with n = 0 and n = 4: decryption fails
		assertFailsWith<IllegalStateException> { receiver.receive(0) { error("bad tag") } }
		assertFailsWith<IllegalStateException> { receiver.receive(4) { error("bad tag") } }

		for (n in 0..4) assertContentEquals(keys[n], receiver.keyOf(n), "message $n")
	}

	@Test
	fun aForgedLateMessageDoesNotUseUpTheKeptKey() = runTest {
		val keys = senderKeys(3)
		val receiver = ReceivingRatchet(root)
		receiver.keyOf(2)

		assertFailsWith<IllegalStateException> { receiver.receive(1) { error("bad tag") } }

		assertContentEquals(keys[1], receiver.keyOf(1))
	}

	@Test
	fun aHugeJumpIsRefusedAndChangesNothing() = runTest {
		val keys = senderKeys(4)
		val receiver = ReceivingRatchet(root, maxSkip = 3)

		for (n in listOf(4, Int.MAX_VALUE)) {
			assertFailsWith<RatchetError.TooFarAhead>("message $n") { receiver.keyOf(n) }
		}
		assertContentEquals(keys[3], receiver.keyOf(3), "skipping exactly maxSkip messages is allowed")
		assertContentEquals(keys[0], receiver.keyOf(0))
	}

	@Test
	fun onlyTheNewestSkippedKeysAreKept() = runTest {
		val keys = senderKeys(7)
		val receiver = ReceivingRatchet(root, maxSkip = 3)
		receiver.keyOf(3)       // keeps 0, 1, 2
		receiver.keyOf(6)       // adds 4, 5: one too many twice, so 0 and 1 are dropped

		for (n in listOf(0, 1)) assertFailsWith<RatchetError.Replay>("message $n") { receiver.keyOf(n) }
		for (n in listOf(2, 4, 5)) assertContentEquals(keys[n], receiver.keyOf(n), "message $n")
	}
}
