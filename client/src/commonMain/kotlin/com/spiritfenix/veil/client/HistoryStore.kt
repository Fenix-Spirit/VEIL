package com.spiritfenix.veil.client

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

private const val RECENT_MESSAGES = 20
internal const val HISTORY_FORMAT_VERSION = 1
internal const val HISTORY_INDEX_ID = "histories"
@Serializable
internal data class StoredMessage(val id: String, val fromMe: Boolean, val timestampMillis: Long, val text: String?, val v: Int = HISTORY_FORMAT_VERSION) {
	override fun toString(): String {
		return "StoredMessage(id='$id', fromMe=$fromMe, timestampMillis=$timestampMillis)"
	}
}
@Serializable
private class ContactHistory(val id: String, val next: Int)
@Serializable
private class HistoryIndex(val v: Int = HISTORY_FORMAT_VERSION, val index: Map<String, ContactHistory> = emptyMap())

internal class HistoryStore(private val vault: KeyVault) {
	private val mutex = Mutex()
	private suspend fun readIndex(): HistoryIndex {
		val bytes = vault.get(HISTORY_INDEX_ID) ?: return HistoryIndex()
		val decoded = ProtocolJson.decodeFromString<HistoryIndex>(bytes.decodeToString())
		check(decoded.v == HISTORY_FORMAT_VERSION) { "History index format version mismatch" }
		return decoded
	}
	private suspend fun read(history: ContactHistory, limit: Int): List<StoredMessage> {
		val numbers = maxOf(0, history.next - limit) until history.next
		val result = mutableListOf<StoredMessage>()
		for (i in numbers) {
			val entry = "${history.id}-${i}"
			val bytes = vault.get(entry) ?: continue
			val decoded = ProtocolJson.decodeFromString<StoredMessage>(bytes.decodeToString())
			result.add(decoded)
		}
		return result
	}

	suspend fun append(contact: String, message: StoredMessage) = mutex.withLock {
		val index = readIndex()
		val history = index.index[contact] ?: ContactHistory(Uuid.random().toString(), 0)
		val recent = read(history, RECENT_MESSAGES)
		if (recent.any { it.id == message.id && it.fromMe == message.fromMe }) return@withLock
		val entry = "${history.id}-${history.next}"
		vault.put(entry, ProtocolJson.encodeToString(message).encodeToByteArray())
		val updated = index.index + (contact to ContactHistory(history.id, history.next + 1))
		vault.put(HISTORY_INDEX_ID,ProtocolJson.encodeToString(HistoryIndex(index = updated)).encodeToByteArray())
	}

	suspend fun latest(contact: String, limit: Int): List<StoredMessage> = mutex.withLock {
		val histories = readIndex()
		val history = histories.index[contact] ?: return@withLock emptyList()
		read(history, limit)
	}
}