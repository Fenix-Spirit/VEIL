import com.spiritfenix.veil.protocol.MESSAGE_FORMAT_VERSION
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.protocol.ProtocolJson
import kotlinx.serialization.SerializationException
import kotlin.test.*

class PayloadJsonTest {
	private val firstMessage = Payload(
		PayloadHeader(n = 0, suite = 1, ik = "ik", ek = "ek", spk = 7, opk = 3),
		ct = "AAEC",
	)
	private val laterMessage = Payload(PayloadHeader(n = 5, suite = 1), ct = "AAEC")

	@Test
	fun wireFormatIsPinned() {
		// Literal "v":1, not the constant: bumping a version must be a deliberate act that breaks this test.
		assertEquals(
			"""{"hdr":{"n":5,"suite":1,"v":1},"ct":"AAEC"}""",
			ProtocolJson.encodeToString(laterMessage),
		)
		assertEquals(
			"""{"hdr":{"n":0,"suite":1,"ik":"ik","ek":"ek","spk":7,"opk":3,"v":1},"ct":"AAEC"}""",
			ProtocolJson.encodeToString(firstMessage),
		)
	}

	@Test
	fun unsetOptionalFieldsAreOmitted() {
		val json = ProtocolJson.encodeToString(Payload(PayloadHeader(n = 0,suite = 1, ik = "ik", opk = null), ct = "AAEC"))
		assertFalse("opk" in json)
		assertFalse("null" in json)
	}

	@Test
	fun roundTrips() {
		for (payload in listOf(firstMessage, laterMessage)) {
			assertEquals(payload, ProtocolJson.decodeFromString<Payload>(ProtocolJson.encodeToString(payload)))
		}
	}

	@Test
	fun missingVersionDecodesToDefault() {
		val decoded = ProtocolJson.decodeFromString<Payload>("""{"hdr":{"n":0,"suite":1},"ct":"AAEC"}""")
		assertEquals(MESSAGE_FORMAT_VERSION, decoded.hdr.v)
	}

	@Test
	fun unknownKeysAreIgnored() {
		val decoded = ProtocolJson.decodeFromString<Payload>(
			"""{"hdr":{"n":0,"suite":1,"future":"x"},"ct":"AAEC","extra":1}""",
		)
		assertEquals(Payload(PayloadHeader(n = 0, suite = 1), ct = "AAEC"), decoded)
	}

	@Test
	fun explicitNullIsAcceptedOnInput() {
		val decoded = ProtocolJson.decodeFromString<Payload>("""{"hdr":{"n":0,"suite":1,"opk":null},"ct":"AAEC"}""")
		assertNull(decoded.hdr.opk)
	}

	@Test
	fun missingRequiredFieldIsRejected() {
		assertFailsWith<SerializationException> {
			ProtocolJson.decodeFromString<Payload>("""{"hdr":{"suite":1,"ik":"ik"},"ct":"AAEC"}""")
		}
	}

	@Test
	fun headerWithSuiteIsRejected() {
		assertFailsWith<SerializationException> {
			ProtocolJson.decodeFromString<Payload>("""{"hdr":{"n":2},"ct":"AAEC"}""")
		}
	}
}