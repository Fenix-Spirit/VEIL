import com.spiritfenix.veil.client.net.ConnectionLost
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.client.net.RequestFailed
import com.spiritfenix.veil.protocol.Ack
import com.spiritfenix.veil.protocol.Auth
import com.spiritfenix.veil.protocol.AuthOk
import com.spiritfenix.veil.protocol.ErrorCode
import com.spiritfenix.veil.protocol.ErrorFrame
import com.spiritfenix.veil.protocol.MessageAccepted
import com.spiritfenix.veil.protocol.MessageDeliver
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import io.ktor.websocket.Frame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Our frames over one WebSocket: sending, receiving and the auth frame. */
class RelayConnectionTest {
	private val session = FakeWebSocketSession()
	private val connection = RelayConnection(session)

	private val delivered = MessageDeliver(
		id = "m1",
		from = "bob@server",
		timestampMillis = 1000,
		payload = Payload(PayloadHeader(n = 0, suite = 1), ct = "abc"),
		ephemeral = false,
	)

	// send

	@Test
	fun aFrameIsSentWithItsType() = runTest {
		connection.send(Ack("m1"))

		assertEquals("""{"type":"message.ack","id":"m1","v":1}""", session.nextSentText())
	}

	@Test
	fun sendingOnAClosedConnectionFails() = runTest {
		session.outgoing.close()

		assertFailsWith<ConnectionLost> { connection.send(Ack("m1")) }
	}

	@Test
	fun aConnectionThatDiesIsAFailureAndNotACancellation() = runTest {
		// Ktor cancels its own channels when a connection breaks. Nobody cancelled us.
		session.outgoing.cancel()

		assertFailsWith<ConnectionLost> { connection.send(Ack("m1")) }
	}

	@Test
	fun cancellingASendIsStillACancellation() = runTest {
		// Nobody reads this channel, so send waits forever
		val stuck = RelayConnection(FakeWebSocketSession(outgoing = Channel(Channel.RENDEZVOUS)))
		var thrown: Throwable? = null

		val job = launch(start = CoroutineStart.UNDISPATCHED) {
			try {
				stuck.send(Ack("m1"))
			} catch (e: Throwable) {
				thrown = e
			}
		}
		job.cancelAndJoin()

		assertIs<CancellationException>(thrown)
	}

	// receive

	@Test
	fun framesArriveInOrder() = runTest {
		session.serverSends(MessageAccepted("m0"))
		session.serverSends(delivered)

		assertEquals(MessageAccepted("m0"), connection.receive())
		assertEquals(delivered, connection.receive())
	}

	@Test
	fun aFrameWeCanNotReadIsSkipped() = runTest {
		session.serverSendsText("""{"type":"from.a.newer.server","id":"x","v":1}""")
		session.incoming.send(Frame.Binary(true, byteArrayOf(1, 2, 3)))
		session.serverSends(delivered)

		assertEquals(delivered, connection.receive())
	}

	@Test
	fun aClosedConnectionGivesNull() = runTest {
		session.serverSends(delivered)
		session.incoming.close()

		assertEquals(delivered, connection.receive())
		assertNull(connection.receive())
	}

	// close

	@Test
	fun closingEndsTheWebSocket() = runTest {
		assertTrue(session.isActive)

		connection.close()

		assertFalse(session.isActive)
	}

	// authenticate

	@Test
	fun theFirstFrameCarriesTheToken() = runTest {
		launch { connection.authenticate("access-1") }

		val auth = assertIs<Auth>(session.nextSent())
		session.serverSends(AuthOk(auth.id))

		assertEquals("access-1", auth.token)
	}

	@Test
	fun aMessageRightAfterAuthOkIsNotLost() = runTest {
		session.serverSends(AuthOk("a1"))
		session.serverSends(delivered)

		connection.authenticate("access-1")

		assertEquals(delivered, connection.receive())
	}

	@Test
	fun aRefusedTokenFailsLikeA401() = runTest {
		session.serverSends(ErrorFrame("a1", ErrorCode.UNAUTHENTICATED, retryable = false))

		val error = assertFailsWith<RequestFailed> { connection.authenticate("expired") }

		assertEquals(401, error.status)
	}

	@Test
	fun anotherErrorDoesNotLookLikeARefusedToken() = runTest {
		session.serverSends(ErrorFrame("a1", ErrorCode.WRONG_VERSION, retryable = false))

		val error = assertFailsWith<RequestFailed> { connection.authenticate("access-1") }

		assertNull(error.status)
	}

	@Test
	fun authenticatingOnADeadConnectionFails() = runTest {
		session.outgoing.close()

		assertFailsWith<RequestFailed> { connection.authenticate("access-1") }
	}

	@Test
	fun closingBeforeTheAnswerFails() = runTest {
		session.incoming.close()

		val error = assertFailsWith<RequestFailed> { connection.authenticate("access-1") }

		assertNull(error.status)
	}
}
