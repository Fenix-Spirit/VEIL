import com.spiritfenix.veil.storage.accounts.FileAccounts
import com.spiritfenix.veil.storage.accounts.LocalAccount
import com.spiritfenix.veil.storage.vault.PassphraseKeyVault
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.*

class FileAccountsTest {
	// like the first start: the accounts folder doesn't exist yet
	private val root = Files.createTempDirectory("accounts-test").resolve("accounts")
	private val accounts = FileAccounts(root)

	private suspend fun createVault(id: String) {
		PassphraseKeyVault.open(accounts.storage(id), "correct horse", iterations = 1_000)
	}

	@Test
	fun atFirstThereAreNoAccounts() = runTest {
		assertEquals(emptyList(), accounts.list())
	}

	// "Add account" was pressed and the app closed before a passphrase was chosen
	@Test
	fun aFolderWithoutAVaultIsNotAnAccount() = runTest {
		accounts.storage(accounts.create())

		assertEquals(emptyList(), accounts.list())
	}

	@Test
	fun aVaultWithoutANameIsListed() = runTest {
		val id = accounts.create()
		createVault(id)

		assertEquals(listOf(LocalAccount(id, name = null)), accounts.list())
	}

	@Test
	fun theNameIsStillThereAfterARestart() = runTest {
		val id = accounts.create()
		createVault(id)
		accounts.setName(id, "alice@server")

		assertEquals(listOf(LocalAccount(id, "alice@server")), FileAccounts(root).list())
	}

	@Test
	fun accountsAreListedByName() = runTest {
		for (name in listOf("carol@server", "alice@server", "bob@server")) {
			val id = accounts.create()
			createVault(id)
			accounts.setName(id, name)
		}

		assertEquals(listOf("alice@server", "bob@server", "carol@server"), accounts.list().map { it.name })
	}

	@Test
	fun accountsDoNotShareData() = runTest {
		val first = accounts.create()
		val second = accounts.create()

		accounts.storage(first).write("something", byteArrayOf(1))

		assertNull(accounts.storage(second).read("something"))
	}

	@Test
	fun anIdThatPointsSomewhereElseIsRefused() {
		assertFailsWith<IllegalArgumentException> { accounts.storage("../elsewhere") }
	}
}
