import com.spiritfenix.veil.client.Conversation
import com.spiritfenix.veil.client.OwnKeys
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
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
