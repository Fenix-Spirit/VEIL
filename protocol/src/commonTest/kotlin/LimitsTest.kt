import com.spiritfenix.veil.protocol.*
import kotlin.test.Test
import kotlin.test.assertTrue

class LimitsTest {
	@Test
	fun aFullestPaddedMessageFitsInOneFrame() {
		// 16 KB padded bucket + 12-byte IV + 16-byte tag, as Base64url without padding (4 characters per 3 bytes).
		val ciphertextChars = ((16 * 1024 + 28) * 4 + 2) / 3
		val frame = SendMessage(
			id = "00000000-0000-0000-0000-000000000000",
			to = "a".repeat(32) + "@server",
			payload = Payload(
				PayloadHeader(
					n = 0,
					suite = 1,
					start = SessionStart(
						ik = "A".repeat(1500),
						sk = "A".repeat(44),        // Ed25519 public key
						sig = "A".repeat(88),       // Ed25519 signature
						ek = "A".repeat(1500),
						spk = 1,
						opk = 1,
					),
				),
				ct = "A".repeat(ciphertextChars),
			),
		)
		val size = ProtocolJson.encodeToString(ClientFrame.serializer(), frame).encodeToByteArray().size
		assertTrue(size < MAX_FRAME_BYTES, "largest legitimate frame is $size bytes, limit is $MAX_FRAME_BYTES")
	}
}