import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.chat.MessageState
import com.spiritfenix.veil.client.chat.StoredMessage
import com.spiritfenix.veil.client.conversation.ConversationState
import com.spiritfenix.veil.client.conversation.ConversationViewModel
import com.spiritfenix.veil.protocol.CURRENT_TERMS_VERSION
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
