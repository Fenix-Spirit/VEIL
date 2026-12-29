package com.spiritfenix.veil.client.chat

import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

private const val RECENT_MESSAGES = 20
internal const val HISTORY_FORMAT_VERSION = 1
internal const val HISTORY_INDEX_ID = "histories"
@Serializable
internal data class StoredMessage(val id: String, val fromMe: Boolean, val timestampMillis: Long, val text: String?, val sent: Boolean = true, val payload: Payload? = null, val v: Int = HISTORY_FORMAT_VERSION) {
	override fun toString(): String {
		return "StoredMessage(id='$id', fromMe=$fromMe, timestampMillis=$timestampMillis)"
	}
}
@Serializable
private data class ContactHistory(val id: String, val next: Int, val readUpTo: Int)
@Serializable
private class HistoryIndex(val v: Int = HISTORY_FORMAT_VERSION, val index: Map<String, ContactHistory> = emptyMap())

internal class HistoryStore(private val vault: KeyVault) {
	private val mutex = Mutex()
	private val _changes = MutableStateFlow(0)
	val changes: StateFlow<Int> = _changes.asStateFlow()

	private fun updateChanges() = _changes.update { it + 1 }
	private suspend fun readIndex(): HistoryIndex {
		val bytes = vault.get(HISTORY_INDEX_ID) ?: return HistoryIndex()
		val decoded = ProtocolJson.decodeFromString<HistoryIndex>(bytes.decodeToString())
		check(decoded.v == HISTORY_FORMAT_VERSION) { "History index format version mismatch" }
		return decoded
	}
	private suspend fun read(history: ContactHistory, limit: Int): List<StoredMessage> {
		val result = mutableListOf<StoredMessage>()
		for (i in history.next - 1 downTo 0) {
			if (result.size == limit) break
			val entry = "${history.id}-${i}"
			val bytes = vault.get(entry) ?: continue
			val decoded = ProtocolJson.decodeFromString<StoredMessage>(bytes.decodeToString())
			result.add(decoded)
		}
		return result.reversed()
	}
	private suspend fun locate(contact: String, id: String): Pair<String, StoredMessage>? {
		val index = readIndex()
		val history = index.index[contact] ?: return null
		for (number in history.next - 1 downTo 0) {
			val entry = "${history.id}-${number}"
			val bytes = vault.get(entry) ?: continue
			val decoded = ProtocolJson.decodeFromString<StoredMessage>(bytes.decodeToString())
			if (decoded.id == id && decoded.fromMe) {
				return entry to decoded
			}
		}
		return null
	}

	suspend fun append(contact: String, message: StoredMessage) = mutex.withLock {
		val index = readIndex()
		val history = index.index[contact] ?: ContactHistory(Uuid.random().toString(), 0, 0)
		val recent = read(history, RECENT_MESSAGES)
		if (recent.any { it.id == message.id && it.fromMe == message.fromMe }) return@withLock
		val entry = "${history.id}-${history.next}"
		vault.put(entry, ProtocolJson.encodeToString(message).encodeToByteArray())
		val updated = index.index + (contact to history.copy(next = history.next + 1))
		vault.put(HISTORY_INDEX_ID, ProtocolJson.encodeToString(HistoryIndex(index = updated)).encodeToByteArray())
		updateChanges()
	}

	suspend fun latest(contact: String, limit: Int): List<StoredMessage> = mutex.withLock {
		val histories = readIndex()
		val history = histories.index[contact] ?: return@withLock emptyList()
		read(history, limit)
	}

	suspend fun update(contact: String, id: String, change: (StoredMessage) -> StoredMessage) = mutex.withLock {
		val [entry, message] = locate(contact, id) ?: error("No such message")
		vault.put(entry, ProtocolJson.encodeToString(change(message)).encodeToByteArray())
		updateChanges()
	}

	suspend fun find(contact: String, id: String): StoredMessage? = mutex.withLock {
		locate(contact, id)?.second
	}

	suspend fun remove(contact: String, id: String) = mutex.withLock {
		val entry = locate(contact, id) ?: return@withLock
		vault.destroy(entry.first)
		updateChanges()
		val histories = readIndex()
		val history = histories.index[contact] ?: return@withLock
		if (read(history, 1).isEmpty()) {
			vault.put(HISTORY_INDEX_ID, ProtocolJson.encodeToString(HistoryIndex(index = histories.index - contact)).encodeToByteArray())
		}
	}

	suspend fun lastMessages(): Map<String, StoredMessage> = mutex.withLock {
		val histories = readIndex()
		histories.index.mapNotNull { [contact, history] ->
			read(history, 1).firstOrNull()?.let { contact to it }
		}.toMap()
	}

	suspend fun markAsRead(contact: String) = mutex.withLock {
		val histories = readIndex()
		val history = histories.index[contact] ?: return@withLock
		if (history.readUpTo == history.next) return@withLock
		val updated = history.copy(readUpTo = history.next)
		val updatedIndex = histories.index + (contact to updated)
		vault.put(HISTORY_INDEX_ID, ProtocolJson.encodeToString(HistoryIndex(index = updatedIndex)).encodeToByteArray())
		updateChanges()
	}

	suspend fun unreadCounts(): Map<String, Int> = mutex.withLock {
		val histories = readIndex()
		histories.index.mapNotNull { [contact, history] ->
			var count = 0
			for (number in history.readUpTo until history.next) {
				val entry = "${history.id}-${number}"
				val bytes = vault.get(entry) ?: continue
				val message = ProtocolJson.decodeFromString<StoredMessage>(bytes.decodeToString())
				if (!message.fromMe) count++
			}
			if (count > 0) contact to count else null
		}.toMap()
	}
}