import com.spiritfenix.veil.client.conversation.Conversation
import com.spiritfenix.veil.client.conversation.ConversationStore
import com.spiritfenix.veil.client.chat.HistoryStore
import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.conversation.Messenger
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.yield
import kotlin.test.assertNotNull

/** Helpers shared by the client tests. */

internal suspend fun newOwnKeys(oneTimePrekeyCount: Int = 1): OwnKeys =
	OwnKeys.generate(assertNotNull(CipherSuites.byId(1)), oneTimePrekeyCount)

/** What GET /v1/keys/{handle} answers for these keys. */
internal fun OwnKeys.asFetchedBundle(handle: String = "bob@server"): FetchedKeyBundle {
	val bundle = toKeyBundle()
	return FetchedKeyBundle(
		handle = handle,
		identitySigningKey = bundle.identitySigningKey,
		identityAgreementKey = bundle.identityAgreementKey,
		identityAgreementSignature = bundle.identityAgreementSignature,
		signedPrekey = bundle.signedPrekey,
		oneTimePrekey = bundle.oneTimePrekeys.firstOrNull(),
		suite = bundle.suite,
	)
}

internal suspend fun Conversation.sendText(text: String): Payload = encrypt(text.encodeToByteArray())

internal suspend fun Conversation.readText(payload: Payload): String = decrypt(payload).decodeToString()

/** The same message with one changed character, so it can't be decrypted. */
internal fun Payload.damaged(): Payload = copy(ct = (if (ct.first() == 'A') "B" else "A") + ct.drop(1))

/** A new device that registered with these keys. */
internal suspend fun messengerWith(keys: OwnKeys, wrap: (KeyVault) -> KeyVault = { it }): Messenger {
	val vault = FakeDisk().openVault()
	KeyStore(vault).saveOwnKeys(keys)
	return Messenger(KeyStore(wrap(vault)), ConversationStore(wrap(vault)))
}

/** A history on its own disk, for tests that don't look at a restart. */
internal suspend fun emptyHistory() = HistoryStore(FakeDisk().openVault())

/** Lets other coroutines run in the middle of every operation, like a real disk does. */
internal class SlowVault(private val vault: KeyVault) : KeyVault {
	override suspend fun put(id: String, key: ByteArray) { yield(); vault.put(id, key) }
	override suspend fun get(id: String): ByteArray? = vault.get(id).also { yield() }
	override suspend fun destroy(id: String) { yield(); vault.destroy(id) }
}

/** The app "crashes" after [allowedPuts] writes. */
internal class CrashingVault(private val vault: KeyVault, private var allowedPuts: Int) : KeyVault {
	override suspend fun put(id: String, key: ByteArray) {
		if (allowedPuts-- <= 0) error("crash")
		vault.put(id, key)
	}
	override suspend fun get(id: String) = vault.get(id)
	override suspend fun destroy(id: String) = vault.destroy(id)
}
