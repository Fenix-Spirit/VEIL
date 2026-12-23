import com.spiritfenix.veil.protocol.*
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class FramesTest {
	private val auth: ClientFrame = Auth(
		id = "a1",
		token = "tok"
	)
	private val message: ClientFrame = SendMessage(
		id = "m1",
		to = "alice@server",
		ephemeral = true,
		payload = Payload(
			hdr = PayloadHeader(
				n = 2,
				suite = 1
			),
			ct = "AECC"
		)
	)
	private val delivery: ServerFrame = MessageDeliver(
		id = "m1",
		from = "bob@server",
		timestampMillis = 1_764_000_000_000L,
		payload = Payload(hdr = PayloadHeader(n = 2, suite = 1), ct = "AECC"),
		ephemeral = true
	)

	private val clientFrames: List<ClientFrame> = listOf(auth,
		message,
		Ack("m9")
	)
	private val serverFrames: List<ServerFrame> = listOf(
		delivery, AuthOk("a1"),
		MessageAccepted("m1"),
		MessageExpired("m2"),
		ErrorFrame("e0", ErrorCode.INTERNAL_ERROR,true)
	)

	@Test
	fun everyFrameRoundTrips() {
		for (f in clientFrames) assertEquals(f, ProtocolJson.decodeFromString<ClientFrame>(ProtocolJson.encodeToString(f)))
		for (f in serverFrames) assertEquals(f, ProtocolJson.decodeFromString<ServerFrame>(ProtocolJson.encodeToString(f)))
	}

	@Test
	fun clientFrameShapeTest() {
		val jsonAuth = ProtocolJson.encodeToString(auth)
		val jsonMessage = ProtocolJson.encodeToString(message)
		assertEquals("""{"type":"auth","id":"a1","token":"tok","v":1}""", jsonAuth)
		assertEquals("""{"type":"message.send","id":"m1","to":"alice@server","payload":{"hdr":{"n":2,"suite":1,"v":1},"ct":"AECC"},"ephemeral":true,"v":1}""", jsonMessage)
	}

	@Test
	fun serverFrameShapeTest() {
		val json = ProtocolJson.encodeToString(delivery)
		assertEquals("""{"type":"message.deliver","id":"m1","from":"bob@server","timestampMillis":1764000000000,"payload":{"hdr":{"n":2,"suite":1,"v":1},"ct":"AECC"},"ephemeral":true,"v":1}""", json)
	}

	@Test
	fun frameDirectionsCannotBeConfused() {
		val server: ServerFrame = AuthOk("a1")
		assertFailsWith<SerializationException> {
			ProtocolJson.decodeFromString<ClientFrame>(ProtocolJson.encodeToString(server))
		}
		assertFailsWith<SerializationException> {
			ProtocolJson.decodeFromString<ServerFrame>(ProtocolJson.encodeToString(auth))
		}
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
	fun usersHidden(){
		assertFalse("bob@server" in delivery.toString())
		assertFalse("alice@server" in message.toString())
	}

	@Test
	fun missingSenderFails(){
		assertFailsWith<SerializationException> {
			ProtocolJson.decodeFromString<ServerFrame>("""{"type":"message.deliver","id":"m1","timestampMillis":1764000000000,"payload":{"hdr":{"n":2,"v":1},"ct":"AECC"},"ephemeral":true,"v":1}""")
		}
	}

	@Test
	fun errorFrame(){
		for (e in ErrorCode.entries){
			val frame = ErrorFrame("e0", e,true)
			val json = ProtocolJson.encodeToString<ServerFrame>(frame)
			assertEquals("""{"type":"error","id":"e0","code":"${e.name}","retryable":true,"v":1}""", json)
			val decoded = ProtocolJson.decodeFromString<ServerFrame>(json)
			assertEquals(frame, decoded)
		}
	}

	@Test
	fun missingCodeReturnsUnknown() {
		val json = """{"type":"error","id":"e0","code":"new_error","retryable":true,"v":1}"""
		assertEquals(ErrorFrame("e0", ErrorCode.UNKNOWN_ERROR,true), ProtocolJson.decodeFromString<ServerFrame>(json))
	}
}