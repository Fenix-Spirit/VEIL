package com.spiritfenix.veil.shared.crypto.vault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.*
import java.nio.file.attribute.PosixFilePermissions

class FileBlobStorage(private val dir: Path) : BlobStorage {
	init {
		Files.createDirectories(dir)
		runCatching { Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------")) }
	}

	private fun path(name: String): Path {
		require('/' !in name && '\\' !in name && ".." !in name) { "bad name" }
		return dir.resolve(name)
	}

	override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
		path(name).takeIf { Files.exists(it) }?.let { Files.readAllBytes(it) }
	}

	override suspend fun write(name: String, data: ByteArray) = withContext(Dispatchers.IO) {
		val tmp = Files.createTempFile(dir, "tmp", ".part")
		Files.write(tmp, data)
		runCatching { Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------")) }
		Files.move(tmp, path(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
		Unit
	}

	override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
		Files.deleteIfExists(path(name))
		Unit
	}
}