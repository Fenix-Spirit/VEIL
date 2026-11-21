package com.spiritfenix.veil.shared.crypto.vault

import kotlinx.browser.localStorage
import kotlin.io.encoding.Base64

class LocalStorageBlobStorage(private val prefix: String = "vault:") : BlobStorage {
	override suspend fun read(name: String): ByteArray? =
		localStorage.getItem(prefix + name)?.let { Base64.decode(it) }
	override suspend fun write(name: String, data: ByteArray) {
		localStorage.setItem(prefix + name, Base64.encode(data))
	}
	override suspend fun delete(name: String) { localStorage.removeItem(prefix + name) }
}