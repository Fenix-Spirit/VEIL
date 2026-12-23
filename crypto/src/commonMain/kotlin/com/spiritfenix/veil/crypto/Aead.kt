package com.spiritfenix.veil.crypto

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import kotlin.coroutines.cancellation.CancellationException

class DecryptionFailed : Exception("Decryption failed")

interface Aead {
	suspend fun seal(key: ByteArray, plaintext: ByteArray, associatedData: ByteArray): ByteArray

	/** Throws [DecryptionFailed] if anything was changed or the key is wrong. */
	suspend fun open(key: ByteArray, sealed: ByteArray, associatedData: ByteArray): ByteArray
}

object AesGcmAead: Aead {
	private val provider = CryptographyProvider.Default.get(AES.GCM)
	override suspend fun seal(key: ByteArray, plaintext: ByteArray, associatedData: ByteArray): ByteArray {
		require(key.size == 32) { "Key must be 32 bytes long" }
		val key = provider.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, key)
		return key.cipher().encrypt(plaintext, associatedData)
	}

	override suspend fun open(key: ByteArray, sealed: ByteArray, associatedData: ByteArray): ByteArray {
		require(key.size == 32) { "Key must be 32 bytes long" }
		val key = provider.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, key)
		return try {
			key.cipher().decrypt(sealed, associatedData)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Throwable) {
			throw DecryptionFailed()
		}
	}
}