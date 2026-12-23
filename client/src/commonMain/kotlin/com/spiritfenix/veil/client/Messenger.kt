package com.spiritfenix.veil.client

import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.protocol.Payload

internal const val ONLY_DEVICE = "only"

internal class Messenger(private val keys: KeyStore, private val conversations: ConversationStore) {
	/**
	 * null being returned indicates that the payload was a replayed message
	 */
	suspend fun receive(contact: String, payload: Payload, ephemeral: Boolean = false): ByteArray? {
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
			return null
		}
		conversations.save(contact, ONLY_DEVICE, conversation)
    	if (existing == null) {
			conversation.usedPrekeyId?.let { keys.deleteOneTimePrekey(it) }
		}
		return plaintext
	}
}