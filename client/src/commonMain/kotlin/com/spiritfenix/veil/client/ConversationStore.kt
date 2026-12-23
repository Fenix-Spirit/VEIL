package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlin.collections.emptyList
import kotlin.uuid.Uuid

internal const val CONVERSATION_INDEX_ID = "conversations"
private const val INDEX_FORMAT_VERSION = 1

@Serializable
internal class ConversationEntry(val contact: String, val device: String, val id: String)

@Serializable
private class SavedIndex(val v: Int = INDEX_FORMAT_VERSION, val entries: List<ConversationEntry>)

internal class ConversationStore(private val vault: KeyVault) {
	private val mutex = Mutex()

	private suspend fun readEntries(): List<ConversationEntry>  {
		val stored = vault.get(CONVERSATION_INDEX_ID) ?: return emptyList()
    	val decoded = ProtocolJson.decodeFromString<SavedIndex>(stored.decodeToString())
		check(decoded.v == INDEX_FORMAT_VERSION) { "Unsupported index format: ${decoded.v}" }
		return decoded.entries
	}

	suspend fun save(contact: String, device: String, conversation: Conversation) = mutex.withLock {
		val entries = readEntries()
		val known = entries.find { it.contact == contact && it.device == device }
		val entry = known ?: ConversationEntry(contact, device, Uuid.random().toString())
		vault.put(entry.id, ProtocolJson.encodeToString(conversation.toSaved()).encodeToByteArray())
		if (known == null) {
			vault.put(CONVERSATION_INDEX_ID, ProtocolJson.encodeToString(SavedIndex(entries = entries + entry)).encodeToByteArray())
		}
	}

	suspend fun load(contact: String, device: String): Conversation? = mutex.withLock {
		val entries = readEntries()
		val savedConversation = entries.find { it.contact == contact && it.device == device }?.let { entry ->
			val stored = checkNotNull(vault.get(entry.id)) { "Conversation is in the index but not in the vault" }
			ProtocolJson.decodeFromString<SavedConversation>(stored.decodeToString())
		} ?: return@withLock null
		return Conversation.restore(savedConversation)
	}

	suspend fun list(): List<ConversationEntry> = mutex.withLock {
		readEntries()
	}
}