import com.spiritfenix.veil.client.net.ConnectionLost
import com.spiritfenix.veil.client.relay.RelayClient
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.protocol.ErrorCode
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.MessageAccepted
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.protocol.SendMessage
import io.ktor.websocket.Frame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Step C12c: sending a message and waiting for the server's answer.
 * The time in runTest is not real, so waiting for a timeout takes no time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelayClientSendTest {
	private fun message(id: String) =
		SendMessage(id = id, to = "bob@server", payload = Payload(PayloadHeader(n = 0, suite = 1), ct = "abc"))

	/** A client whose loop is already running. The loop stops by itself at the end of the test. */
	private suspend fun TestScope.runningClient(session: FakeWebSocketSession): RelayClient {
		val client = RelayClient(RelayConnection(session), messengerWith(newOwnKeys()), emptyHistory(), answerTimeout = 10.seconds) { _, _ -> }
		backgroundScope.launch { client.run() }
		return client
	}

	@Test
	fun sendWaitsUntilTheServerAccepts() = runTest {
		val session = FakeWebSocketSession()
		val client = runningClient(session)

		val sending = launch { client.send(message("m1")) }

		assertEquals(message("m1"), session.nextSent())
		runCurrent()
		assertTrue(sending.isActive, "there is no answer yet")
		session.serverSends(MessageAccepted("m1"))
		runCurrent()
		assertTrue(sending.isCompleted)
	}

	@Test
	fun theAnswerToAnotherMessageDoesNotCount() = runTest {
		val session = FakeWebSocketSession()
		val client = runningClient(session)
		val first = launch { client.send(message("m1")) }
		val second = launch { client.send(message("m2")) }
		runCurrent()

		session.serverSends(MessageAccepted("m2"))
		runCurrent()
		assertTrue(second.isCompleted)
		assertTrue(first.isActive, "only m2 was accepted")

		session.serverSends(MessageAccepted("m1"))
		runCurrent()
		assertTrue(first.isCompleted)
	}

	@Test
	fun aVeryFastAnswerIsNotMissed() = runTest {
		// This server answers before the client's send even returns
		val session = object : FakeWebSocketSession() {
			override suspend fun send(frame: Frame) {
				super.send(frame)
				serverSends(MessageAccepted("m1"))
				delay(1.seconds)
			}
		}

		runningClient(session).send(message("m1"))
	}

	@Test
	fun anErrorForThisMessageFails() = runTest {
		val session = FakeWebSocketSession()
		val client = runningClient(session)
		launch {
			session.nextSent()
			session.serverSends(ErrorFrame("m1", ErrorCode.TOO_MANY_REQUESTS, retryable = true))
		}

		val error = assertFailsWith<RequestFailed> { client.send(message("m1")) }

		assertFalse(error is ConnectionLost, "the server refused it: sending it again would not help")
		assertTrue(currentTime < 10_000, "it must not wait for the timeout")
	}

	@Test
	fun noAnswerFailsAfterTheTimeout() = runTest {
		val client = runningClient(FakeWebSocketSession())

		val error = assertFailsWith<RequestFailed> { client.send(message("m1")) }

		assertFalse(error is ConnectionLost, "the connection is still open")
		assertEquals(10_000, currentTime)
	}

	@Test
	fun aClosedConnectionFailsWithoutWaiting() = runTest {
		val session = FakeWebSocketSession()
		val client = runningClient(session)
		launch {
			session.nextSent()
			session.incoming.close()
		}

		assertFailsWith<ConnectionLost> { client.send(message("m1")) }

		assertTrue(currentTime < 10_000, "nobody can answer any more")
	}

	@Test
	fun theSameMessageCanBeSentAgain() = runTest {
		val session = FakeWebSocketSession()
		val client = runningClient(session)
		assertFailsWith<RequestFailed> { client.send(message("m1")) }
		val firstTime = session.nextSent()

		val again = launch { client.send(message("m1")) }

		assertEquals(firstTime, session.nextSent())
		session.serverSends(MessageAccepted("m1"))
		runCurrent()
		assertTrue(again.isCompleted)
	}

	@Test
	fun cancellingIsStillACancellation() = runTest {
		val client = runningClient(FakeWebSocketSession())
		var thrown: Throwable? = null
		val sending = launch {
			try {
				client.send(message("m1"))
			} catch (e: Throwable) {
				thrown = e
			}
		}
		runCurrent()

		sending.cancelAndJoin()

		assertIs<CancellationException>(thrown)
	}
}
