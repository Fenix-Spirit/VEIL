package com.spiritfenix.veil.shared.crypto.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AndroidFileBlobStorage(private val dir: File) : BlobStorage {
	init { dir.mkdirs() }
	private fun file(name: String): File {
		require('/' !in name && ".." !in name) { "bad name" }
		return File(dir, name)
	}
	override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
		file(name).takeIf { it.exists() }?.readBytes()
	}
	override suspend fun write(name: String, data: ByteArray) = withContext(Dispatchers.IO) {
		val tmp = File(dir, "$name.part"); tmp.writeBytes(data)
		val target = file(name)
		if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) }
	}
	override suspend fun delete(name: String) = withContext(Dispatchers.IO) { file(name).delete(); Unit }
}

class KeystoreKeyVault(
	private val storage: BlobStorage,
	private val alias: String = "vault-wrapping-key",
) : KeyVault {
	private val keyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

	private fun wrappingKey(): SecretKey {        // blocking: call only inside withContext(IO)
		(keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
		val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
		generator.init(
			KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
				.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
				.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
				.setKeySize(256)
				.build()
		)
		return generator.generateKey()
	}

	override suspend fun put(id: String, key: ByteArray) {
		val blob = withContext(Dispatchers.IO) {
			val cipher = Cipher.getInstance("AES/GCM/NoPadding")
			cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
			cipher.updateAAD(id.encodeToByteArray())
			cipher.iv + cipher.doFinal(key)
		}
		storage.write(entryName(id), blob)
	}

	override suspend fun get(id: String): ByteArray? {
		val blob = storage.read(entryName(id)) ?: return null
		return withContext(Dispatchers.IO) {
			val cipher = Cipher.getInstance("AES/GCM/NoPadding")
			cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
			cipher.updateAAD(id.encodeToByteArray())
			cipher.doFinal(blob, 12, blob.size - 12)
		}
	}

	override suspend fun destroy(id: String) = storage.delete(entryName(id))

	/** Deletes the wrapping key: every entry it protected becomes unreadable. */
	suspend fun destroyAll() = withContext(Dispatchers.IO) { keyStore.deleteEntry(alias) }
}