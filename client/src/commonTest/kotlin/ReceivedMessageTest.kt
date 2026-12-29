import com.spiritfenix.veil.client.conversation.Incoming
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.conversation.ReceivedMessage
import com.spiritfenix.veil.client.conversation.toReceived
import com.spiritfenix.veil.protocol.MessageDeliver
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Step C14b, part 3a: what the app is told about a message that arrived. */
class ReceivedMessageTest {
	private fun delivery(ephemeral: Boolean = false) = MessageDeliver(
		id = "m1",
		from = "alice@server",
		timestampMillis = 1000,
		payload = Payload(PayloadHeader(n = 0, suite = 1), ct = ""),
		ephemeral = ephemeral,
	)

	private fun message(text: String) = Incoming.Message(text.encodeToByteArray())

	@Test
	fun aMessageBecomesText() {
		val expected = ReceivedMessage(
			id = "m1",
			from = "alice@server",
			timestampMillis = 1000,
			content = MessageContent.Text("olá, tudo bem? 👋"),
		)

		assertEquals(expected, message("olá, tudo bem? 👋").toReceived(delivery()))
	}

	@Test
	fun problemsAreShownToo() {
		assertEquals<MessageContent?>(
			MessageContent.Unreadable,
			Incoming.Unreadable.toReceived(delivery())?.content,
		)
		assertEquals<MessageContent?>(
			MessageContent.NeedsUpdate,
			Incoming.NeedsUpdate.toReceived(delivery())?.content,
		)
	}

	@Test
	fun aMessageThatWasAlreadyReadIsNotShownAgain() {
		assertNull(Incoming.AlreadyRead.toReceived(delivery()))
	}

	@Test
	fun ephemeralMessagesAreNotChatMessages() {
		assertNull(message("typing").toReceived(delivery(ephemeral = true)))
		assertNull(Incoming.Unreadable.toReceived(delivery(ephemeral = true)))
	}

	@Test
	fun bytesThatAreNotTextDoNotCrashTheApp() {
		// A contact with a changed app can encrypt anything, and 0xFF is never valid in UTF-8
		val garbage = Incoming.Message(byteArrayOf('h'.code.toByte(), 'i'.code.toByte(), 0xFF.toByte()))

		assertEquals<MessageContent?>(MessageContent.Text("hi\uFFFD"), garbage.toReceived(delivery())?.content)
	}

	@Test
	fun theTextIsNotInToString() {
		// toString ends up in logs and crash reports
		val received = assertNotNull(message("a secret").toReceived(delivery()))

		assertFalse("a secret" in received.toString())
		assertFalse("a secret" in received.content.toString())
	}
}
