import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.SendResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.seconds

/** Step C14c: two real clients, one real server, and a real network connection between them. */
class FirstMessageTest {

	@Test
	fun aMessageArrives() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		val bobInbox = goOnline(bob)

		assertEquals(SendResult.Sent, alice.send("bob@server", "hello Bob"))

		val received = bobInbox.receive()
		assertEquals("alice@server", received.from)
		assertEquals("hello Bob", assertIs<MessageContent.Text>(received.content).text)
	}

	@Test
	fun aConversationGoesBothWays() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		val aliceInbox = goOnline(alice)
		val bobInbox = goOnline(bob)

		alice.send("bob@server", "hello Bob")
		assertEquals("hello Bob", bobInbox.nextText())
		bob.send("alice@server", "hello Alice")
		assertEquals("hello Alice", aliceInbox.nextText())
		alice.send("bob@server", "how are you?")
		assertEquals("how are you?", bobInbox.nextText())
	}

	@Test
	fun messagesSentWhileBobIsOfflineArriveWhenHeConnects() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		val texts = listOf("one", "two", "three")

		for (text in texts) assertEquals(SendResult.Sent, alice.send("bob@server", text))
		assertEquals(3, server.waitingFor("bob"), "the server must keep them until Bob connects")

		val bobInbox = goOnline(bob)
		assertEquals(texts, List(3) { bobInbox.nextText() })
	}

	@Test
	fun theServerDeletesAMessageOnlyAfterItWasShown() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		val waitingWhileShown = CompletableDeferred<Int>()
		launch {
			bob.connect { waitingWhileShown.complete(server.waitingFor("bob")) }
		}

		alice.send("bob@server", "hello Bob")

		assertEquals(1, waitingWhileShown.await(), "the message was deleted before Bob saw it")
		// the ack travels over the network, so the deletion takes a moment
		val deleted = withTimeoutOrNull(5.seconds) {
			while (server.waitingFor("bob") > 0) delay(10)
			true
		}
		assertNotNull(deleted, "the server still has the message 5 seconds after Bob saw it")
	}

	@Test
	fun theServerNeverSeesTheText() = endToEnd { server ->
		val secret = "the cat sleeps under the blue table"
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		val bobInbox = goOnline(bob)

		alice.send("bob@server", secret)

		// Bob can read it, so the message really contained the text ...
		assertEquals(secret, bobInbox.nextText())
		// ... but what the server stored does not show it, not even after removing the Base64
		val payload = server.queue.everStored.single().payload
		assertFalse(secret in payload.toString())
		val bytes = Base64.getUrlDecoder().decode(payload.ct)
		assertFalse(secret in String(bytes, Charsets.ISO_8859_1))
	}

	@Test
	fun writingToSomeoneWithoutAnAccount() = endToEnd { server ->
		val alice = server.newUser("alice")
		goOnline(alice)

		assertEquals(SendResult.UnknownContact, alice.send("nobody@server", "hello?"))

		assertEquals(emptyList(), alice.messages("nobody@server", limit = 50), "a typing mistake must not create a chat")
	}
}
