import com.spiritfenix.veil.crypto.HashRatchet
import com.spiritfenix.veil.crypto.Kdf
import com.spiritfenix.veil.crypto.ReceivingRatchet
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals

/** The ratchets must use the Kdf of the suite they are given, or a new suite would silently keep the old one. */
class RatchetKdfTest {
	/** Not a real Kdf: it returns the length of the label, so its output is easy to recognise. */
	private object FakeKdf : Kdf {
		override suspend fun derive(input: ByteArray, info: String) = ByteArray(32) { info.length.toByte() }
	}

	private val root = ByteArray(32)
	private val fakeMessageKey = ByteArray(32) { 3 }        // "msg" has 3 letters

	@Test
	fun theSendingRatchetUsesTheGivenKdf() = runTest {
		assertContentEquals(fakeMessageKey, HashRatchet(root, kdf = FakeKdf).next())
	}

	@Test
	fun theReceivingRatchetUsesTheGivenKdf() = runTest {
		ReceivingRatchet(root, kdf = FakeKdf).receive(0) { assertContentEquals(fakeMessageKey, it) }
	}
}
