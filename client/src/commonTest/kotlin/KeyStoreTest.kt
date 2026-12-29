import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.keys.OWN_KEYS_ID
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.client.toBase64
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.KeyPair
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import com.spiritfenix.veil.storage.vault.BlobStorage
import com.spiritfenix.veil.storage.vault.PassphraseKeyVault
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** Stands for the disk: it keeps its content when the vault is closed and opened again. */
class FakeDisk : BlobStorage {
	val files = mutableMapOf<String, ByteArray>()
	override suspend fun read(name: String) = files[name]?.copyOf()
	override suspend fun write(name: String, data: ByteArray) { files[name] = data.copyOf() }
	override suspend fun delete(name: String) { files.remove(name) }

	/** What starting the app looks like. Few iterations, to keep the tests fast. */
	suspend fun openVault() = PassphraseKeyVault.open(this, "correct horse", iterations = 1_000)
}

/** Step C6a: the device's own keys are saved in the vault and survive a restart. */
class KeyStoreTest {
	private val suite = assertNotNull(CipherSuites.byId(1))

	private suspend fun newKeys() = OwnKeys.generate(suite, oneTimePrekeyCount = 3)

	private fun OwnKeys.allPairs(): List<KeyPair> =
		listOf(signing, agreement, signedPrekey) + oneTimePrekeys.toList().sortedBy { it.first }.map { it.second }

	@Test
	fun aNewDeviceHasNoKeys() = runTest {
		assertNull(KeyStore(FakeDisk().openVault()).loadOwnKeys())
	}

	@Test
	fun everyKeySurvivesARestart() = runTest {
		val disk = FakeDisk()
		val saved = newKeys()
		KeyStore(disk.openVault()).saveOwnKeys(saved)

		val loaded = assertNotNull(KeyStore(disk.openVault()).loadOwnKeys())

		assertEquals(saved.toKeyBundle(), loaded.toKeyBundle())
		assertEquals(saved.oneTimePrekeys.keys, loaded.oneTimePrekeys.keys)
		for ((before, after) in saved.allPairs().zip(loaded.allPairs())) {
			assertContentEquals(before.publicKey, after.publicKey)
			assertContentEquals(before.privateKey, after.privateKey)
		}
	}

	@Test
	fun aMessageSentWhileTheAppWasClosedCanStillBeRead() = runTest {
		val disk = FakeDisk()
		val bobKeys = newKeys()
		KeyStore(disk.openVault()).saveOwnKeys(bobKeys)
		val bundle = bobKeys.toKeyBundle()
		val fetched = FetchedKeyBundle(
			handle = "bob@server",
			identitySigningKey = bundle.identitySigningKey,
			identityAgreementKey = bundle.identityAgreementKey,
			identityAgreementSignature = bundle.identityAgreementSignature,
			signedPrekey = bundle.signedPrekey,
			oneTimePrekey = bundle.oneTimePrekeys.first(),
			suite = bundle.suite,
		)
		val message = Conversation.start(newKeys(), fetched).encrypt("hi Bob".encodeToByteArray())

		val loaded = assertNotNull(KeyStore(disk.openVault()).loadOwnKeys())
		assertEquals("hi Bob", Conversation.answer(loaded, message.hdr).decrypt(message).decodeToString())
	}

	@Test
	fun savingAgainReplacesTheKeys() = runTest {
		val store = KeyStore(FakeDisk().openVault())
		store.saveOwnKeys(newKeys())
		val second = newKeys()
		store.saveOwnKeys(second)
		assertEquals(second.toKeyBundle(), assertNotNull(store.loadOwnKeys()).toKeyBundle())
	}

	// ---- step C14b, part 2a: a registration that is tried again must use the same keys

	@Test
	fun aNewDeviceCreatesItsKeysAndSavesThem() = runTest {
		val disk = FakeDisk()

		val created = KeyStore(disk.openVault()).loadOrCreateOwnKeys(suite)

		val saved = assertNotNull(KeyStore(disk.openVault()).loadOwnKeys(), "the keys must be on the disk")
		assertEquals(created.toKeyBundle(), saved.toKeyBundle())
	}

	@Test
	fun keysThatWereAlreadySavedAreUsedAgain() = runTest {
		val disk = FakeDisk()
		val first = KeyStore(disk.openVault()).loadOrCreateOwnKeys(suite)

		val second = KeyStore(disk.openVault()).loadOrCreateOwnKeys(suite)

		assertEquals(first.toKeyBundle(), second.toKeyBundle())
	}

	@Test
	fun twoCallsAtTheSameTimeGetTheSameKeys() = runTest {
		// for example, two quick clicks on "Register"
		val store = KeyStore(SlowVault(FakeDisk().openVault()))

		val (first, second) = coroutineScope { List(2) { async { store.loadOrCreateOwnKeys(suite) } }.awaitAll() }

		assertEquals(first.toKeyBundle(), second.toKeyBundle())
	}

	@Test
	fun keysThatCouldNotBeSavedAreNotReturned() = runTest {
		// the server must never receive keys that this device would lose
		val store = KeyStore(CrashingVault(FakeDisk().openVault(), allowedPuts = 0))

		assertFailsWith<IllegalStateException> { store.loadOrCreateOwnKeys(suite) }
	}

	@Test
	fun noPrivateKeyIsReadableOnTheDisk() = runTest {
		val disk = FakeDisk()
		val keys = newKeys()
		KeyStore(disk.openVault()).saveOwnKeys(keys)

		val everything = disk.files.values.joinToString("\n") { it.decodeToString() }
		for (pair in keys.allPairs()) assertFalse(pair.privateKey.toBase64() in everything)
	}

	@Test
	fun aFormatFromANewerVersionIsRefused() = runTest {
		val vault = FakeDisk().openVault()
		val store = KeyStore(vault)
		store.saveOwnKeys(newKeys())
		val text = assertNotNull(vault.get(OWN_KEYS_ID)).decodeToString()
		assertTrue("\"v\":1" in text, "the saved data must say which format it uses")
		vault.put(OWN_KEYS_ID, text.replace("\"v\":1", "\"v\":2").encodeToByteArray())

		assertFailsWith<IllegalStateException> { store.loadOwnKeys() }
	}
}
