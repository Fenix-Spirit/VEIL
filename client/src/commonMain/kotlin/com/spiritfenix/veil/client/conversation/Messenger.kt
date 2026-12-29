package com.spiritfenix.veil.client.conversation

import com.spiritfenix.veil.client.keys.KeyStore
import com.spiritfenix.veil.client.keys.OwnKeys
import com.spiritfenix.veil.crypto.HandshakeFailed
import com.spiritfenix.veil.crypto.RatchetError
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val ONLY_DEVICE = "only"

internal class Messenger(private val keys: KeyStore, private val conversations: ConversationStore) {
	private val mutex = Mutex()

	private suspend fun ownKeys(): OwnKeys {
		return checkNotNull(keys.loadOwnKeys()) { "Own keys have not been initialized" }
	}
	private fun List<Conversation>.chosen(): Conversation? = minByOrNull { it.identities }

	/**
	 * null being returned indicates that the payload was a replayed message. The caller must acknowledge the replayed message but not show it.
	 */
	suspend fun receive(
		contact: String,
		payload: Payload,
		ephemeral: Boolean = false,
		beforeSaving: suspend (ByteArray) -> Unit = {},
	): ByteArray? = mutex.withLock {
		val all = conversations.loadAll(contact, ONLY_DEVICE)
		val existing = if (payload.hdr.start != null) {
			all.find { !it.startedByMe }
		} else {
			all.chosen()
		}
		val conversation = existing ?: Conversation.answer(
			ownKeys(),
			payload.hdr
		)
		if (all.any { it.contactIdentity != conversation.contactIdentity }) throw HandshakeFailed()
		if (existing != null) {
			conversation.usedPrekeyId?.let { keys.deleteOneTimePrekey(it) }
		}
		val plaintext = try {
			conversation.decrypt(payload, ephemeral)
		} catch (e: RatchetError.Replay) {
			return@withLock null
		}
		beforeSaving(plaintext)
		conversations.save(contact, ONLY_DEVICE, conversation)
    	if (existing == null) {
			conversation.usedPrekeyId?.let { keys.deleteOneTimePrekey(it) }
		}
		plaintext
	}

	suspend fun send(contact: String, plaintext: ByteArray, ephemeral: Boolean = false): Payload = mutex.withLock {
		val existing = checkNotNull(conversations.loadAll(contact, ONLY_DEVICE).chosen()) { "Conversation not found" }
		val payload = existing.encrypt(plaintext, ephemeral)
		conversations.save(contact, ONLY_DEVICE, existing)
		payload
	}

	suspend fun hasConversation(contact: String): Boolean = mutex.withLock{
		conversations.list().any { it.contact == contact && it.device == ONLY_DEVICE }
	}

	/**
	 * The bundle must be fetched before calling start.
	 *
	 * An existing conversation is kept
	 */
	suspend fun start(contact: String, bundle: FetchedKeyBundle) = mutex.withLock {
		if (conversations.loadAll(contact, ONLY_DEVICE).isNotEmpty()) return@withLock
		val conversation = Conversation.start(
			ownKeys(),
			bundle
		)
		conversations.save(contact, ONLY_DEVICE, conversation)
	}
}