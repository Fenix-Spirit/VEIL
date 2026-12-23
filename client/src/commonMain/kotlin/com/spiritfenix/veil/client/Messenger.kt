package com.spiritfenix.veil.client

import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.protocol.Payload
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val ONLY_DEVICE = "only"

internal class Messenger(private val keys: KeyStore, private val conversations: ConversationStore) {
	private val mutex = Mutex()

	/**
	 * null being returned indicates that the payload was a replayed message. The caller must acknowledge the replayed message but not show it.
	 */
	suspend fun receive(contact: String, payload: Payload, ephemeral: Boolean = false): ByteArray? = mutex.withLock {
		val existing = conversations.load(contact, ONLY_DEVICE)
		val conversation = existing ?: Conversation.answer(
			checkNotNull(keys.loadOwnKeys()) { "Own keys have not been initialized" },
			payload.hdr
		)
		if (existing != null) {
			conversation.usedPrekeyId?.let { keys.deleteOneTimePrekey(it) }
		}
		val plaintext = try {
			conversation.decrypt(payload, ephemeral)
		} catch (e: RatchetError.Replay) {
			return@withLock null
		}
		conversations.save(contact, ONLY_DEVICE, conversation)
    	if (existing == null) {
			conversation.usedPrekeyId?.let { keys.deleteOneTimePrekey(it) }
		}
		plaintext
	}

	suspend fun send(contact: String, plaintext: ByteArray, ephemeral: Boolean = false): Payload = mutex.withLock {
		val existing = checkNotNull(conversations.load(contact, ONLY_DEVICE)) { "Conversation not found" }
		val payload = existing.encrypt(plaintext, ephemeral)
		conversations.save(contact, ONLY_DEVICE, existing)
		payload
	}
}