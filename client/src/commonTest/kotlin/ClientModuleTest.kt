import com.spiritfenix.veil.client.VeilClient
import com.spiritfenix.veil.client.auth.AuthViewModel
import com.spiritfenix.veil.client.chat.ChatsViewModel
import com.spiritfenix.veil.client.clientModule
import com.spiritfenix.veil.client.conversation.ConversationViewModel
import com.spiritfenix.veil.client.unlock.UnlockViewModel
import com.spiritfenix.veil.storage.vault.BlobStorage
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ClientModuleTest {
	@BeforeTest
	fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterTest
	fun resetMain() = Dispatchers.resetMain()

	// Koin only finds a missing definition when it is asked for, so ask for every ViewModel here
	@Test
	fun koinCanBuildEveryViewModel() = runTest {
		val disk = FakeDisk()
		val client = VeilClient("https://veil.test", MockEngine { error("no request expected") }, disk.openVault())
		// what each app provides itself
		val platform = module { single<BlobStorage> { disk } }

		val koin = koinApplication { modules(clientModule, platform) }.koin

		assertIs<UnlockViewModel>(koin.get<UnlockViewModel>())
		assertIs<AuthViewModel>(koin.get<AuthViewModel> { parametersOf(client) })
		assertIs<ChatsViewModel>(koin.get<ChatsViewModel> { parametersOf(client) })
		assertIs<ConversationViewModel>(koin.get<ConversationViewModel> { parametersOf(client, "bob@server") })
	}
}
