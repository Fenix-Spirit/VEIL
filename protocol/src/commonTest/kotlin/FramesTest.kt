import com.spiritfenix.veil.protocol.*
import kotlinx.serialization.SerializationException
import kotlin.test.*

class FramesTest {
	private val auth: ClientFrame = Auth(
		id = "a1",
		token = "tok"
	)
	private val message: ClientFrame = SendMessage(
		id = "m1",
		to = "t1",
		ephemeral = true,
		payload = Payload(
			hdr = PayloadHeader(
				n = 2
			),
			ct = "AECC"
		)
	)
	@Test
	fun shapeTest() {
		val jsonAuth = ProtocolJson.encodeToString(auth)
		val jsonMessage = ProtocolJson.encodeToString(message)
		assertEquals("""{"type":"auth","id":"a1","token":"tok","v":1}""", jsonAuth)
		assertEquals("""{"type":"message.send","id":"m1","to":"t1","payload":{"hdr":{"n":2,"v":1},"ct":"AECC"},"ephemeral":true,"v":1}""", jsonMessage)
	}

	@Test
	fun roundTrip() {
		val jsonAuth = ProtocolJson.encodeToString(auth)
		val jsonMessage = ProtocolJson.encodeToString(message)
		assertEquals(auth, ProtocolJson.decodeFromString<ClientFrame>(jsonAuth))
		assertEquals(message, ProtocolJson.decodeFromString<ClientFrame>(jsonMessage))
	}

	@Test
	fun invalidType() {
		assertFailsWith<SerializationException> {
			ProtocolJson.decodeFromString<ClientFrame>("""{"type":"wrong","id":"w1"}""")
		}
	}

	@Test
	fun missingType() {
		assertFailsWith<SerializationException> {
			ProtocolJson.decodeFromString<ClientFrame>("""{"id":"w1"}""")
		}
	}
	@Test
	fun authTokenHidden(){
		assertFalse("tok" in auth.toString())
	}

	@Test
	fun messageAcknowledged(){
		assertEquals(Ack("m9"), ProtocolJson.decodeFromString<ClientFrame>("""{"type":"message.ack","id":"m9"}"""))
	}
}