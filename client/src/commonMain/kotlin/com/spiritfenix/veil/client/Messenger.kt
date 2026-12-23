package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.Payload

internal const val ONLY_DEVICE = "only"

internal class Messenger(private val keys: KeyStore, private val conversations: ConversationStore) {
	suspend fun receive(contact: String, payload: Payload, ephemeral: Boolean = false): ByteArray {
		val existing = conversations.load(contact, ONLY_DEVICE)
		val conversation = existing ?: Conversation.answer(
			checkNotNull(keys.loadOwnKeys()) { "Own keys have not been initialized" },
			payload.hdr
		)
		val plaintext = conversation.decrypt(payload, ephemeral)
		conversations.save(contact, ONLY_DEVICE, conversation)
		payload.hdr.start?.opk?.let { keys.deleteOneTimePrekey(it) }
		return plaintext
	}
}