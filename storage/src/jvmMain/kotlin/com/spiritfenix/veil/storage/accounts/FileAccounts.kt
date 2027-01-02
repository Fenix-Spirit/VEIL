package com.spiritfenix.veil.storage.accounts

import com.spiritfenix.veil.storage.vault.BlobStorage
import com.spiritfenix.veil.storage.vault.FileBlobStorage
import com.spiritfenix.veil.storage.vault.PassphraseKeyVault
import java.nio.file.Files
import java.nio.file.Path

import kotlin.uuid.Uuid

class FileAccounts(private val root: Path) : Accounts {
	override suspend fun list(): List<LocalAccount> {
		if (!Files.isDirectory(root)) return emptyList()

		val ids = Files.list(root).use { paths ->
			paths.filter { Files.isDirectory(it) }.map { it.fileName.toString() }.toList()
		}
		return ids.mapNotNull { id ->
			val accountStorage = storage(id)
			if (!PassphraseKeyVault.exists(accountStorage)) return@mapNotNull null
			LocalAccount(id, accountStorage.read("name")?.decodeToString())
		}.sortedBy { it.name }
	}

	override fun create(): String {
		return Uuid.random().toString()
	}

	override fun storage(id: String): BlobStorage {
		require(Uuid.parseOrNull(id) != null)
		return FileBlobStorage(root.resolve(id))
	}

	override suspend fun setName(id: String, name: String) {
		storage(id).write("name", name.encodeToByteArray())
	}
}