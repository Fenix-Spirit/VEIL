import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.ChatsState
import com.spiritfenix.veil.client.chat.ChatsViewModel
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.NewChat
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.relay.RelayConnection
import com.spiritfenix.veil.protocol.CURRENT_TERMS_VERSION
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ChatsViewModelTest {
	@BeforeTest
	fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterTest
	fun resetMain() = Dispatchers.resetMain()

	private val disk = FakeDisk()

	private suspend fun client(engine: MockEngine = MockEngine { error("no request expected") }) =
		VeilClient("https://veil.test", engine, disk.openVault())

	private suspend fun ChatsViewModel.ready() =
		assertIs<ChatsState.Ready>(state.first { it != ChatsState.Loading })

	@Test
	fun withoutMessagesTheListIsEmpty() = runTest {
		assertEquals(emptyList(), ChatsViewModel(client()).ready().chats)
	}

	@Test
	fun savedChatsAreListedNewestFirst() = runTest {
		val history = HistoryStore(disk.openVault())
		history.append("bob@server", StoredMessage("1", fromMe = false, timestampMillis = 1_000, text = "older"))
		history.append("carol@server", StoredMessage("2", fromMe = false, timestampMillis = 2_000, text = "newer"))

		val chats = ChatsViewModel(client()).ready().chats

		assertEquals(listOf("carol@server", "bob@server"), chats.map { it.contact })
		assertEquals(listOf(1, 1), chats.map { it.unread })
	}

	// ---- the connection

	@Test
	fun withoutAConnectionTheListSaysOffline() = runTest {
		assertFalse(ChatsViewModel(client()).ready().online)
	}

	@Test
	fun theListFollowsTheConnection() = runTest {
		val client = client(MockEngine { request ->
			if (request.url.encodedPath == "/v1/auth/register") accountCreated()
			else respond("", HttpStatusCode.NotFound)
		})
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		val viewModel = ChatsViewModel(client)

		val connection = backgroundScope.launch { client.serve(RelayConnection(FakeWebSocketSession())) {} }
		viewModel.state.first { it is ChatsState.Ready && it.online }

		connection.cancelAndJoin()
		viewModel.state.first { it is ChatsState.Ready && !it.online }
	}

	// shows that connect() really asks the client, which refuses when nobody is logged in
	@Test
	fun connectingNeedsALogin() = runTest {
		val viewModel = ChatsViewModel(client())

		assertFailsWith<IllegalStateException> { viewModel.connect() }
	}

	// ---- starting a new chat

	/** A view model for alice, whose handle is alice@server. */
	private suspend fun alices(): ChatsViewModel {
		val client = client(MockEngine { accountCreated() })
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		return ChatsViewModel(client)
	}

	@Test
	fun aNameBecomesAHandleOnTheSameServer() = runTest {
		assertEquals<NewChat>(NewChat.Open("bob@server"), alices().newChat("Bob"))
	}

	@Test
	fun spacesAroundTheNameAreIgnored() = runTest {
		assertEquals<NewChat>(NewChat.Open("bob@server"), alices().newChat("  bob "))
	}

	@Test
	fun aNameThatCannotExistIsRefused() = runTest {
		assertEquals<NewChat>(NewChat.InvalidUsername, alices().newChat("ana maria"))
	}

	@Test
	fun youCannotStartAChatWithYourself() = runTest {
		assertEquals<NewChat>(NewChat.Yourself, alices().newChat("Alice"))
	}

	@Test
	fun loggingOutEndsTheSession() = runTest {
		val client = client(MockEngine { accountCreated() })
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)

		ChatsViewModel(client).logout()

		client.watchLogin().first { it == null }
	}

	@Test
	fun aNewMessageAppearsByItself() = runTest {
		val client = client(MockEngine { accountCreated() })
		client.register("alice", "correct horse", CURRENT_TERMS_VERSION, ageConfirmed = true)
		val viewModel = ChatsViewModel(client)
		assertEquals(emptyList(), viewModel.ready().chats)

		// there is no connection, so the message is saved and then waits
		backgroundScope.launch { client.send("bob", "hello") }

		val updated = viewModel.state.first { it is ChatsState.Ready && it.chats.isNotEmpty() }
		assertEquals("bob", assertIs<ChatsState.Ready>(updated).chats.single().contact)
	}
}
