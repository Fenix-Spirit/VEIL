import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.conversation.ConversationState
import com.spiritfenix.veil.client.conversation.ConversationViewModel
import com.spiritfenix.veil.client.conversation.MessageContent
import com.spiritfenix.veil.client.conversation.SendProblem
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.protocol.CURRENT_TERMS_VERSION
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationViewModelTest {
	@BeforeTest
	fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterTest
	fun resetMain() = Dispatchers.resetMain()

	private val disk = FakeDisk()
	private val bob = "bob@server"

	private suspend fun client(engine: MockEngine = MockEngine { error("no request expected") }) =
		VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun ConversationViewModel.ready() =
		assertIs<ConversationState.Ready>(state.first { it != ConversationState.Loading })

	@Test
	fun aChatWithoutMessagesIsEmpty() = runTest {
		assertEquals(emptyList(), ConversationViewModel(client(), bob).ready().messages)
	}

	@Test
	fun onlyThisContactsMessagesAreListedOldestFirst() = runTest {
		val history = HistoryStore(disk.openVault())
		history.append(bob, StoredMessage("1", fromMe = false, timestampMillis = 1_000, text = "hi"))
		history.append(bob, StoredMessage("2", fromMe = true, timestampMillis = 2_000, text = "hello"))
		history.append("carol@server", StoredMessage("3", fromMe = false, timestampMillis = 3_000, text = "other chat"))

		val messages = ConversationViewModel(client(), bob).ready().messages

		assertEquals(listOf("1", "2"), messages.map { it.id })
		assertEquals(listOf(MessageState.RECEIVED, MessageState.SENT), messages.map { it.state })
	}

	// ---- sending

	/** Logged in as alice. Every request after registering gets [answer], by default "not found". */
	private suspend fun loggedIn(
		answer: MockRequestHandleScope.() -> HttpResponseData = { respond("", HttpStatusCode.NotFound) },
	): VeilClient {
		val client = client(MockEngine { request ->
			if (request.url.encodedPath == "/v1/auth/register") accountCreated() else answer()
		})
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		return client
	}

	private fun MockRequestHandleScope.keys(bundle: FetchedKeyBundle) = respond(
		ProtocolJson.encodeToString(FetchedKeyBundle.serializer(), bundle),
		HttpStatusCode.OK,
		headersOf(HttpHeaders.ContentType, "application/json"),
	)

	private fun TestScope.connect(client: VeilClient) {
		backgroundScope.launch { client.serve(RelayConnection(FakeWebSocketSession())) {} }
	}

	/** The first state that fits. */
	private suspend fun ConversationViewModel.await(fits: (ConversationState.Ready) -> Boolean) =
		assertIs<ConversationState.Ready>(state.first { it is ConversationState.Ready && fits(it) })

	@Test
	fun aSentMessageWaitsWhileThereIsNoConnection() = runTest {
		val viewModel = ConversationViewModel(loggedIn(), bob)

		viewModel.send("hello")

		val ready = viewModel.await { it.messages.isNotEmpty() }
		assertEquals(MessageState.WAITING, ready.messages.single().state)
	}

	@Test
	fun blankTextIsNotSent() = runTest {
		val viewModel = ConversationViewModel(loggedIn(), bob)

		viewModel.send("   ")
		viewModel.send("real")

		val ready = viewModel.await { it.messages.isNotEmpty() }
		assertEquals(MessageContent.Text("real"), ready.messages.single().content)
	}

	@Test
	fun aTextThatIsTooLongComesBack() = runTest {
		val viewModel = ConversationViewModel(loggedIn(), bob)
		val long = "a".repeat(100_000)

		viewModel.send(long)

		val ready = viewModel.await { it.problem != null }
		assertEquals(SendProblem.TextTooLong, ready.problem)
		assertEquals(long, ready.returnedText)
		assertEquals(emptyList(), ready.messages)
	}

	@Test
	fun anUnknownContactGivesTheTextBack() = runTest {
		val client = loggedIn()
		val viewModel = ConversationViewModel(client, bob)
		connect(client)

		viewModel.send("hi")

		val ready = viewModel.await { it.problem != null && it.messages.isEmpty() }
		assertEquals(SendProblem.UnknownContact, ready.problem)
		assertEquals("hi", ready.returnedText)
	}

	@Test
	fun aServerErrorKeepsTheMessageAsNotSent() = runTest {
		val client = loggedIn { respond("", HttpStatusCode.InternalServerError) }
		val viewModel = ConversationViewModel(client, bob)
		connect(client)

		viewModel.send("hi")

		val ready = viewModel.await { it.problem != null && it.messages.singleOrNull()?.state == MessageState.NOT_SENT }
		assertEquals(SendProblem.ServerError, ready.problem)
		assertNull(ready.returnedText, "the message is still in the chat")
	}

	@Test
	fun keysThatCannotBeTrustedAreReported() = runTest {
		// a real signature, but made by someone else
		val wrong = newOwnKeys().asFetchedBundle().identityAgreementSignature
		val bundle = newOwnKeys().asFetchedBundle().copy(handle = bob, identityAgreementSignature = wrong)
		val client = loggedIn { keys(bundle) }
		val viewModel = ConversationViewModel(client, bob)
		connect(client)

		viewModel.send("hi")

		val ready = viewModel.await { it.problem != null }
		assertEquals(SendProblem.UntrustedKeys, ready.problem)
		assertNull(ready.returnedText, "the message stays in the chat")
	}

	@Test
	fun anUnknownSuiteNeedsANewerApp() = runTest {
		val bundle = newOwnKeys().asFetchedBundle().copy(handle = bob, suite = 99)
		val client = loggedIn { keys(bundle) }
		val viewModel = ConversationViewModel(client, bob)
		connect(client)

		viewModel.send("hi")

		val ready = viewModel.await { it.problem != null }
		assertEquals(SendProblem.NeedsNewerApp, ready.problem)
		assertNull(ready.returnedText, "the message stays in the chat")
	}

	// ---- the connection and read marks

	@Test
	fun theConversationFollowsTheConnection() = runTest {
		val client = loggedIn()
		val viewModel = ConversationViewModel(client, bob)
		assertFalse(viewModel.ready().online)

		connect(client)

		viewModel.await { it.online }
	}

	/** Two messages from bob that alice hasn't read. */
	private suspend fun saveTwoUnread() {
		val history = HistoryStore(disk.openVault())
		history.append(bob, StoredMessage("1", fromMe = false, timestampMillis = 1_000, text = "hi"))
		history.append(bob, StoredMessage("2", fromMe = false, timestampMillis = 2_000, text = "there?"))
	}

	// the ViewModel stays alive after the screen is gone, so it must not mark anything by itself
	@Test
	fun loadingTheMessagesDoesNotMarkThemRead() = runTest {
		saveTwoUnread()
		val client = client()

		ConversationViewModel(client, bob).await { it.messages.size == 2 }

		assertEquals(2, client.chats().single().unread)
	}

	@Test
	fun markingAsReadClearsTheCount() = runTest {
		saveTwoUnread()
		val client = client()
		val viewModel = ConversationViewModel(client, bob)
		viewModel.await { it.messages.size == 2 }

		viewModel.markAsRead()

		client.watchChats().first { it.single().unread == 0 }
	}

	// ---- trying again

	/** A message that was saved but never reached the server. */
	private suspend fun saveNotSent() = HistoryStore(disk.openVault())
		.append(bob, StoredMessage("id 1", fromMe = true, timestampMillis = 1_000, text = "hi Bob", sent = false))

	@Test
	fun tryingAgainPutsTheMessageBackInTheQueue() = runTest {
		val client = loggedIn()
		saveNotSent()
		val viewModel = ConversationViewModel(client, bob)
		viewModel.await { it.messages.singleOrNull()?.state == MessageState.NOT_SENT }

		viewModel.sendAgain("id 1")

		viewModel.await { it.messages.singleOrNull()?.state == MessageState.WAITING }
	}

	@Test
	fun tryingAgainForAnUnknownContactGivesTheTextBack() = runTest {
		val client = loggedIn()
		saveNotSent()
		val viewModel = ConversationViewModel(client, bob)
		viewModel.await { it.messages.isNotEmpty() }
		connect(client)

		viewModel.sendAgain("id 1")

		val ready = viewModel.await { it.problem != null && it.messages.isEmpty() }
		assertEquals(SendProblem.UnknownContact, ready.problem)
		assertEquals("hi Bob", ready.returnedText)
	}

	@Test
	fun aServerErrorWhileTryingAgainIsReported() = runTest {
		val client = loggedIn { respond("", HttpStatusCode.InternalServerError) }
		saveNotSent()
		val viewModel = ConversationViewModel(client, bob)
		viewModel.await { it.messages.isNotEmpty() }
		connect(client)

		viewModel.sendAgain("id 1")

		assertEquals(SendProblem.ServerError, viewModel.await { it.problem != null }.problem)
	}

	@Test
	fun aProblemIsForgottenOnceItWasShown() = runTest {
		val viewModel = ConversationViewModel(loggedIn(), bob)
		viewModel.send("a".repeat(100_000))
		viewModel.await { it.problem != null }

		viewModel.problemShown()

		val ready = viewModel.await { it.problem == null }
		assertNull(ready.returnedText)
	}

	@Test
	fun aMessageSentLaterAppearsByItself() = runTest {
		val client = client(MockEngine { accountCreated() })
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		val viewModel = ConversationViewModel(client, bob)
		assertEquals(emptyList(), viewModel.ready().messages)

		// there is no connection, so the message is saved and then waits
		backgroundScope.launch { client.send(bob, "hello") }

		val updated = viewModel.state.first { it is ConversationState.Ready && it.messages.isNotEmpty() }
		assertEquals(MessageState.WAITING, assertIs<ConversationState.Ready>(updated).messages.single().state)
	}
}
