import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.conversation.MAX_PLAINTEXT_BYTES
import com.spiritfenix.veil.client.SendResult
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.VeilClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Step C14b, part 4b: sending while there is no connection.
 * MockEngine can't open a WebSocket, so a message that really leaves is tested in integration-tests.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VeilClientSendTest {
	private val bob = "bob@server"
	private val disk = FakeDisk()
	private val paths = mutableListOf<String>()

	private val engine = MockEngine { request ->
		paths += request.url.encodedPath
		if (request.url.encodedPath == "/v1/auth/register") accountCreated() else respond("", HttpStatusCode.NotFound)
	}

	private suspend fun newClient() = VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun registeredClient() = newClient().also {
		it.register("alice", "correct horse", termsVersion = 1, ageConfirmed = true)
	}

	/** What the app would find after a restart. */
	private suspend fun savedMessages(): List<StoredMessage> = HistoryStore(disk.openVault()).latest(bob, 50)

	/** Waits in real time, because the browser encrypts outside of the fake clock. */
	private suspend fun waitForSavedMessage(): StoredMessage {
		val history = HistoryStore(disk.openVault())
		repeat(500) {
			history.latest(bob, 50).firstOrNull()?.let { return it }
			withContext(Dispatchers.Default) { delay(10.milliseconds) }
		}
		fail("no message for $bob was saved")
	}

	@Test
	fun withoutAConnectionSendWaitsAndUsesNothing() = runTest {
		val client = registeredClient()

		val sending = launch { client.send(bob, "hi Bob") }
		advanceTimeBy(1.hours)
		runCurrent()
		// Ktor doesn't use the fake clock, so a request that shouldn't happen gets some real time to show up
		withContext(Dispatchers.Default) { delay(100.milliseconds) }
		runCurrent()

		assertTrue(sending.isActive, "it must still be waiting for a connection")
		assertEquals(listOf("/v1/auth/register"), paths, "fetching the bundle now could waste a prekey")
		sending.cancelAndJoin()
	}

	@Test
	fun sendingNeedsAnAccount() = runTest {
		// without this check it would wait forever, because connect needs an account too
		assertFailsWith<IllegalStateException> { newClient().send(bob, "hi Bob") }

		assertEquals(emptyList(), savedMessages())
	}

	// ---- step C16c, part 2a: the text is saved before anything else happens

	@Test
	fun theTextIsSavedWhileItWaitsForAConnection() = runTest {
		val client = registeredClient()
		val before = Clock.System.now().toEpochMilliseconds()

		val sending = launch { client.send(bob, "hi Bob") }
		val saved = waitForSavedMessage()
		sending.cancelAndJoin() // the user closes the app

		assertEquals(listOf(saved), savedMessages())
		assertEquals("hi Bob", saved.text)
		assertTrue(saved.fromMe)
		assertFalse(saved.sent, "the server never confirmed it")
		assertNull(saved.payload, "nothing is encrypted before there is a connection")
		assertTrue(saved.timestampMillis in before..Clock.System.now().toEpochMilliseconds())
	}

	@Test
	fun capitalLettersGoToTheSameChat() = runTest {
		val client = registeredClient()

		val sending = launch { client.send("Bob@Server", "hi Bob") }

		assertEquals("hi Bob", waitForSavedMessage().text)
		sending.cancelAndJoin()
	}

	@Test
	fun aTextThatIsTooLongIsRefusedAndNotSaved() = runTest {
		// "é" is one character but two bytes, and the limit counts bytes
		val tooLong = "é".repeat(MAX_PLAINTEXT_BYTES / 2 + 1)
		val client = registeredClient()

		// real time, so that a send that waits for a connection fails here after 5 seconds
		val result = withContext(Dispatchers.Default) {
			withTimeout(5.seconds) { client.send(bob, tooLong) }
		}

		assertEquals<SendResult>(SendResult.TextTooLong, result)
		assertEquals(emptyList(), savedMessages(), "it could never be sent, so it would stay in the chat forever")
	}

	@Test
	fun theLongestAllowedTextIsAccepted() = runTest {
		val longest = "é".repeat(MAX_PLAINTEXT_BYTES / 2)
		val client = registeredClient()

		val sending = launch { client.send(bob, longest) }

		assertEquals(longest, waitForSavedMessage().text)
		sending.cancelAndJoin()
	}

	// ---- step C16c, part 3a: "try again" for a message that is already in the history

	private val notSent = StoredMessage("id 1", fromMe = true, timestampMillis = 1_000, text = "hi Bob", sent = false)

	private suspend fun saveEarlier(message: StoredMessage) = HistoryStore(disk.openVault()).append(bob, message)

	/** In real time, so that a call that waits for a connection by mistake fails after 5 seconds. */
	private suspend fun <T> withoutWaiting(call: suspend () -> T): T =
		withContext(Dispatchers.Default) { withTimeout(5.seconds) { call() } }

	@Test
	fun tryingAgainWaitsForAConnectionAndAddsNoSecondMessage() = runTest {
		val client = registeredClient()
		saveEarlier(notSent)

		val sending = launch { client.sendAgain("Bob@Server", notSent.id) }
		advanceTimeBy(1.hours)
		runCurrent()
		withContext(Dispatchers.Default) { delay(100.milliseconds) }
		runCurrent()

		assertTrue(sending.isActive, "it must be waiting for a connection")
		assertEquals(listOf(notSent), savedMessages())
		sending.cancelAndJoin()
	}

	@Test
	fun aMessageThatTheServerConfirmedIsNotSentAgain() = runTest {
		val client = registeredClient()
		saveEarlier(notSent.copy(sent = true))

		assertEquals<SendResult>(SendResult.Sent, withoutWaiting { client.sendAgain(bob, notSent.id) })
	}

	@Test
	fun tryingAgainNeedsAMessageThatExists() = runTest {
		val client = registeredClient()

		val error = assertFailsWith<IllegalStateException> { withoutWaiting { client.sendAgain(bob, "id 1") } }

		// a timeout is an IllegalStateException too on the JVM, so the type alone proves nothing
		assertTrue("No such message" in error.message.orEmpty(), "the error was: ${error.message}")
	}

	@Test
	fun tryingAgainNeedsAnAccount() = runTest {
		saveEarlier(notSent)
		val client = newClient()

		val error = assertFailsWith<IllegalStateException> { withoutWaiting { client.sendAgain(bob, notSent.id) } }

		assertTrue("log in" in error.message.orEmpty(), "the error was: ${error.message}")
	}

	// ---- step C16c, part 3b: only one attempt per message at a time

	@Test
	fun clickingTwiceStartsOnlyOneAttempt() = runTest {
		val client = registeredClient()
		saveEarlier(notSent)
		val firstClick = launch { client.sendAgain(bob, notSent.id) }
		// real time, because the browser reads the vault outside of the fake clock
		withContext(Dispatchers.Default) { delay(100.milliseconds) }
		runCurrent()

		assertEquals<SendResult>(SendResult.AlreadySending, withoutWaiting { client.sendAgain(bob, notSent.id) })
		// the refused click must not end the claim of the first one
		assertEquals<SendResult>(SendResult.AlreadySending, withoutWaiting { client.sendAgain(bob, notSent.id) })

		assertTrue(firstClick.isActive, "the first click is still waiting for a connection")
		firstClick.cancelAndJoin()
	}

	@Test
	fun tryingAgainWhileTheFirstSendStillWaitsIsRefused() = runTest {
		val client = registeredClient()
		val sending = launch { client.send(bob, "hi Bob") }
		val saved = waitForSavedMessage()

		assertEquals<SendResult>(SendResult.AlreadySending, withoutWaiting { client.sendAgain(bob, saved.id) })

		assertTrue(sending.isActive)
		sending.cancelAndJoin()
	}

	@Test
	fun afterAnAttemptEndsTheNextOneIsAllowed() = runTest {
		val client = registeredClient()
		saveEarlier(notSent)
		val cancelled = launch { client.sendAgain(bob, notSent.id) }
		withContext(Dispatchers.Default) { delay(100.milliseconds) }
		runCurrent()
		cancelled.cancelAndJoin()

		val next = launch { client.sendAgain(bob, notSent.id) }
		runCurrent()
		withContext(Dispatchers.Default) { delay(100.milliseconds) }
		runCurrent()

		assertTrue(next.isActive, "it must wait for a connection, not be refused")
		next.cancelAndJoin()
	}

	@Test
	fun anotherMessageIsNotRefused() = runTest {
		val client = registeredClient()
		saveEarlier(notSent)
		saveEarlier(notSent.copy(id = "id 2", text = "are you there?"))
		val first = launch { client.sendAgain(bob, "id 1") }
		val second = launch { client.sendAgain(bob, "id 2") }
		runCurrent()
		withContext(Dispatchers.Default) { delay(100.milliseconds) }
		runCurrent()

		assertTrue(first.isActive)
		assertTrue(second.isActive, "it must wait for a connection, not be refused")
		first.cancelAndJoin()
		second.cancelAndJoin()
	}
}
