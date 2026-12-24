package com.spiritfenix.veil.client

import com.spiritfenix.veil.crypto.CipherSuite
import com.spiritfenix.veil.crypto.KeyPair
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

private const val SAVE_FORMAT_VERSION = 1
internal const val OWN_KEYS_ID = "own-keys"

@Serializable
private data class SavedKeyPair(val publicKey: String, val privateKey: String) {
	override fun toString(): String {
		return "SavedKeyPair()"
	}
}

private fun KeyPair.toSaved() = SavedKeyPair(publicKey.toBase64(), privateKey.toBase64())
private fun SavedKeyPair.toKeyPair() = KeyPair(publicKey.base64ToBytes(), privateKey.base64ToBytes())

@Serializable
private data class SavedOwnKeys(
	val v: Int = SAVE_FORMAT_VERSION,
	val suiteId: Int,
	val signing: SavedKeyPair,
	val agreement: SavedKeyPair,
	val agreementSignature: String,
	val signedPrekeyId: Int,
	val signedPrekey: SavedKeyPair,
	val signedPrekeySignature: String,
	val oneTimePrekeys: Map<Int, SavedKeyPair>,
) {
	override fun toString(): String {
		return "SavedOwnKeys()"
	}
}
private fun SavedOwnKeys.toOwnKeys() = OwnKeys(
	suiteId = suiteId,
	signing = signing.toKeyPair(),
	agreement = agreement.toKeyPair(),
	agreementSignature = agreementSignature.base64ToBytes(),
	signedPrekeyId =  signedPrekeyId,
	signedPrekey = signedPrekey.toKeyPair(),
	signedPrekeySignature = signedPrekeySignature.base64ToBytes(),
	oneTimePrekeys = oneTimePrekeys.mapValues { it.value.toKeyPair() },
)
private fun OwnKeys.toSaved() = SavedOwnKeys(
	suiteId = suiteId,
	signing = signing.toSaved(),
	agreement = agreement.toSaved(),
	agreementSignature = agreementSignature.toBase64(),
	signedPrekeyId = signedPrekeyId,
	signedPrekey = signedPrekey.toSaved(),
	signedPrekeySignature = signedPrekeySignature.toBase64(),
	oneTimePrekeys = oneTimePrekeys.mapValues { it.value.toSaved() },
)

internal class KeyStore(private val vault: KeyVault) {
	private val mutex = Mutex()

	suspend fun saveOwnKeys(keys: OwnKeys) = mutex.withLock {
		write(keys)
	}

	suspend fun loadOwnKeys(): OwnKeys? = mutex.withLock {
		read()
	}

	suspend fun loadOrCreateOwnKeys(suite: CipherSuite): OwnKeys = mutex.withLock {
		return@withLock read() ?: run {
			val keys = OwnKeys.generate(suite)
			write(keys)
			keys
		}
	}

	suspend fun deleteOneTimePrekey(id: Int) = mutex.withLock {
		val keys = read() ?: return@withLock
		if (id !in keys.oneTimePrekeys.keys) return@withLock
		write(keys.withoutOneTimePrekey(id))
	}

	private suspend fun write(keys: OwnKeys) {
		vault.put(OWN_KEYS_ID, ProtocolJson.encodeToString(keys.toSaved()).encodeToByteArray())
	}
	private suspend fun read(): OwnKeys? {
		val bytes = vault.get(OWN_KEYS_ID) ?: return null
		val keys = ProtocolJson.decodeFromString(SavedOwnKeys.serializer(), bytes.decodeToString())
		check(keys.v == SAVE_FORMAT_VERSION) { "Unsupported key format: ${keys.v}" }
		return keys.toOwnKeys()
	}
}