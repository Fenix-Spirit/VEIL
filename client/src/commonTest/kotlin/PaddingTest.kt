import com.spiritfenix.veil.client.conversation.InvalidPadding
import com.spiritfenix.veil.client.conversation.MAX_PLAINTEXT_BYTES
import com.spiritfenix.veil.client.conversation.pad
import com.spiritfenix.veil.client.conversation.unpad
import kotlin.test.*

/**
 * Step C5b: hide the length of a message. Before encrypting, every message is filled up
 * to 1, 4 or 16 KB: 4 bytes with the real length, the message, then zeros.
 */
class PaddingTest {
	private fun message(size: Int) = ByteArray(size) { (it + 1).toByte() }

	@Test
	fun shortMessagesAllHaveTheSameSize() {
		for (text in listOf("", "no", "yes", "a much longer answer than the others")) {
			assertEquals(1024, pad(text.encodeToByteArray()).size, "'$text'")
		}
	}

	@Test
	fun theSmallestBucketThatFitsIsUsed() {
		// 4 bytes of every bucket hold the length
		val expected = mapOf(1020 to 1024, 1021 to 4096, 4092 to 4096, 4093 to 16384, 16380 to 16384)
		for ((size, bucket) in expected) assertEquals(bucket, pad(message(size)).size, "$size bytes")
	}

	@Test
	fun paddingCanBeRemoved() {
		for (size in listOf(0, 1, 255, 256, 1020, 1021, 4093, MAX_PLAINTEXT_BYTES)) {
			assertContentEquals(message(size), unpad(pad(message(size))), "$size bytes")
		}
	}

	@Test
	fun aMessageThatEndsInZerosIsNotCutShort() {
		val message = byteArrayOf(1, 2, 0, 0, 0)
		assertContentEquals(message, unpad(pad(message)))
	}

	@Test
	fun theFormatIsPinned() {
		// 300 = 1 * 256 + 44, biggest byte first
		assertContentEquals(byteArrayOf(0, 0, 1, 44, 1, 2, 3), pad(message(300)).copyOf(7))
	}

	@Test
	fun aMessageThatIsTooLongIsRefused() {
		assertEquals(16380, MAX_PLAINTEXT_BYTES)
		assertFailsWith<IllegalArgumentException> { pad(message(MAX_PLAINTEXT_BYTES + 1)) }
	}

	@Test
	fun brokenPaddingIsRefused() {
		fun withLength(vararg length: Byte) = ByteArray(1024).also { length.copyInto(it) }

		assertFailsWith<InvalidPadding>("empty") { unpad(ByteArray(0)) }
		assertFailsWith<InvalidPadding>("not a bucket") { unpad(ByteArray(1000)) }
		assertFailsWith<InvalidPadding>("longer than the bucket") { unpad(withLength(0, 0, 3, -3)) }   // 1021
		assertFailsWith<InvalidPadding>("negative") { unpad(withLength(-1, -1, -1, -1)) }
	}
}
