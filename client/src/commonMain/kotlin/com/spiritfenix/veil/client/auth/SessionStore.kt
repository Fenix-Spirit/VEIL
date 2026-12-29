package com.spiritfenix.veil.client.auth

import com.spiritfenix.veil.protocol.ProtocolJson
import com.spiritfenix.veil.storage.vault.KeyVault
import kotlinx.serialization.Serializable

internal const val SESSION_ID = "session"
private const val SESSION_FORMAT_VERSION = 1

@Serializable
private data class SavedSession(
	val refreshToken: String,
	val v: Int = SESSION_FORMAT_VERSION
) {
	override fun toString(): String {
		return "SavedSession(v=$v)"
	}
}

internal class SessionStore(private val vault: KeyVault) {
	suspend fun save(refreshToken: String) {
		vault.put(SESSION_ID, ProtocolJson.encodeToString(SavedSession(refreshToken)).encodeToByteArray())
	}

	suspend fun load(): String? {
		val session = vault.get(SESSION_ID)?.let { ProtocolJson.decodeFromString(SavedSession.serializer(), it.decodeToString()) } ?:return null
		check(session.v == SESSION_FORMAT_VERSION) { "Unsupported session format: ${session.v}" }
		return session.refreshToken
	}

	suspend fun delete() {
		vault.destroy(SESSION_ID)
	}

}