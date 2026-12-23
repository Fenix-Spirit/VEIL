import com.spiritfenix.veil.crypto.HashRatchet
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.crypto.ReceivingRatchet
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Step C6b, part 1: a ratchet can be saved and restored.
 * - a restored ratchet continues exactly where the snapshot was taken
 * - a snapshot is a photo: using the ratchet afterwards does not change it
 */
class RatchetStateTest {
	private val root = ByteArray(32) { it.toByte() }

	/** The keys the sender uses for messages 0, 1, 2... */
	private suspend fun senderKeys(count: Int): List<ByteArray> {
		val sender = HashRatchet(root)
		return List(count) { sender.next() }
	}

	private suspend fun ReceivingRatchet.keyOf(counter: Int): ByteArray = receive(counter) { it.copyOf() }

	@Test
	fun aRestoredSenderContinuesWithTheNextKey() = runTest {
		val keys = senderKeys(5)
		val sender = HashRatchet(root)
		repeat(3) { sender.next() }

		val restored = HashRatchet.restore(sender.snapshot())

		for (n in 3..4) {
			assertEquals(n, restored.counter)
			assertContentEquals(keys[n], restored.next(), "message $n")
		}
	}

	@Test
	fun aSenderSnapshotDoesNotChangeWhenTheRatchetMovesOn() = runTest {
		val keys = senderKeys(2)
		val sender = HashRatchet(root)
		sender.next()
		val snapshot = sender.snapshot()

		sender.next()       // overwrites its old chain key with zeros

		val restored = HashRatchet.restore(snapshot)
		assertEquals(1, restored.counter)
		assertContentEquals(keys[1], restored.next())
	}

	@Test
	fun aRestoredReceiverStillReadsLateAndNewMessages() = runTest {
		val keys = senderKeys(6)
		val receiver = ReceivingRatchet(root)
		for (n in listOf(0, 4, 2)) receiver.keyOf(n)        // 1 and 3 are still missing

		val restored = ReceivingRatchet.restore(receiver.snapshot())

		for (n in listOf(3, 5, 1)) assertContentEquals(keys[n], restored.keyOf(n), "message $n")
	}

	@Test
	fun aRestoredReceiverStillRefusesRepeatedMessages() = runTest {
		val receiver = ReceivingRatchet(root)
		for (n in listOf(0, 4, 2)) receiver.keyOf(n)

		val restored = ReceivingRatchet.restore(receiver.snapshot())

		for (n in listOf(0, 2, 4)) {
			assertFailsWith<RatchetError.Replay>("message $n") { restored.keyOf(n) }
		}
	}

	@Test
	fun aReceiverSnapshotDoesNotChangeWhenItsRatchetsAreUsed() = runTest {
		val keys = senderKeys(4)
		val receiver = ReceivingRatchet(root)
		receiver.keyOf(3)       // keeps 0, 1, 2
		val snapshot = receiver.snapshot()

		receiver.keyOf(1)       // the original uses up its kept key

		// each restored ratchet has its own copy too, so the second one still finds key 1
		repeat(2) { assertContentEquals(keys[1], ReceivingRatchet.restore(snapshot).keyOf(1)) }
	}

	@Test
	fun theOldestKeptKeysAreStillDroppedFirst() = runTest {
		val keys = senderKeys(7)
		val receiver = ReceivingRatchet(root, maxSkip = 3)
		receiver.keyOf(3)       // keeps 0, 1, 2

		val restored = ReceivingRatchet.restore(receiver.snapshot(), maxSkip = 3)
		restored.keyOf(6)       // adds 4 and 5, so 0 and 1 are dropped

		for (n in listOf(0, 1)) assertFailsWith<RatchetError.Replay>("message $n") { restored.keyOf(n) }
		for (n in listOf(2, 4, 5)) assertContentEquals(keys[n], restored.keyOf(n), "message $n")
	}
}
