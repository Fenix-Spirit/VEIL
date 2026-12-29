import com.spiritfenix.veil.client.conversation.ReceivedMessage
import com.spiritfenix.veil.client.SendResult
import com.spiritfenix.veil.client.VeilClient
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Step C17e: dropped connections, expired tokens and used up prekeys, with the real server. */
class ReconnectTest {

	/** Alice and Bob are online and have exchanged one message that the server has forgotten again. */
	private suspend fun firstMessage(server: TestServer, alice: VeilClient, inbox: Channel<ReceivedMessage>) {
		alice.send("bob@server", "one")
		assertEquals("one", inbox.nextText())
		while (server.waitingFor("bob") > 0) delay(10.milliseconds)
	}

	@Test
	fun bothKeepChattingAfterTheirConnectionsAreDropped() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		val inbox = goOnline(bob)
		firstMessage(server, alice, inbox)

		server.awaitConnection("bob", old = server.disconnect("bob"))
		alice.send("bob@server", "two")
		assertEquals("two", inbox.nextText())

		server.awaitConnection("alice", old = server.disconnect("alice"))
		alice.send("bob@server", "three")
		assertEquals("three", inbox.nextText())
	}

	@Test
	fun aMessageSentRightAfterADropArrivesOnce() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		val inbox = goOnline(bob)
		firstMessage(server, alice, inbox)

		server.disconnect("alice")
		assertEquals<SendResult>(SendResult.Sent, alice.send("bob@server", "two"))

		assertEquals("two", inbox.nextText())
		delay(200.milliseconds)
		assertTrue(inbox.tryReceive().isFailure, "it must not arrive twice")
	}

	@Test
	fun everyDropAfterAGoodConnectionWaitsOneSecondAgain() = endToEnd { server ->
		server.newUser("alice").also { goOnline(it) }
		server.awaitConnection("alice")
		val start = TimeSource.Monotonic.markNow()

		repeat(3) { server.awaitConnection("alice", old = server.disconnect("alice")) }

		// 1 + 1 + 1 seconds, where a wait that keeps growing would need 1 + 2 + 4
		assertTrue(start.elapsedNow() < 6.seconds, "it took ${start.elapsedNow()}")
	}

	@Test
	fun anExpiredTokenIsRenewedWithoutAskingTheUser() = endToEnd(accessLifetime = Duration.ofSeconds(1)) { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		goOnline(alice)
		val inbox = goOnline(bob)
		server.awaitConnection("alice")
		delay(1500.milliseconds)

		server.awaitConnection("alice", old = server.disconnect("alice"))
		delay(1500.milliseconds)
		// the first message to Bob asks for his key bundle, with a token that has expired again
		alice.send("bob@server", "still here")

		assertEquals("still here", inbox.nextText())
		assertEquals("alice@server", alice.watchLogin().first())
	}

	@Test
	fun usedUpPrekeysAreReplacedAndTheNewOnesWork() = endToEnd { server ->
		val alice = server.newUser("alice")
		val bob = server.newUser("bob")
		server.useUpPrekeys("bob", 100)
		assertEquals(0, server.prekeysLeft("bob"))

		val inbox = goOnline(bob)
		while (server.prekeysLeft("bob") < 100) delay(10.milliseconds)
		goOnline(alice)
		alice.send("bob@server", "hi Bob")

		assertEquals("hi Bob", inbox.nextText())
		assertEquals(99, server.prekeysLeft("bob"), "Alice used one of the new ones")
	}
}
