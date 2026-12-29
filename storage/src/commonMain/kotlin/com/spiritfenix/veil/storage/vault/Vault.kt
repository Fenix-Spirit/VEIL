package com.spiritfenix.veil.storage.vault

import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.PBKDF2
import dev.whyoleg.cryptography.algorithms.SHA256
import dev.whyoleg.cryptography.random.CryptographyRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.io.encoding.Base64
import kotlin.coroutines.cancellation.CancellationException

interface KeyVault {
	suspend fun put(id: String, key: ByteArray)
	suspend fun get(id: String): ByteArray?
	suspend fun destroy(id: String)
}

interface BlobStorage {
	suspend fun read(name: String): ByteArray?
	suspend fun write(name: String, data: ByteArray)
	suspend fun delete(name: String)
}

class WrongPassphraseException : Exception("Wrong passphrase or corrupted vault")
class UnreadableEntryException(id: String) : Exception("Entry cannot be decrypted: $id")
/** Encoded, so an id can never contain path separators or ".." */
fun entryName(id: String): String =
	"entry-" + Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(id.encodeToByteArray())

class PassphraseKeyVault private constructor(
	private val storage: BlobStorage,
	private val wrappingKey: AES.GCM.Key,
) : KeyVault {

	override suspend fun put(id: String, key: ByteArray) {
		val blob = wrappingKey.cipher().encrypt(key, associatedData = id.encodeToByteArray())
		storage.write(entryName(id), blob)
	}

	override suspend fun get(id: String): ByteArray? {
		val blob = storage.read(entryName(id)) ?: return null
		return try {
			wrappingKey.cipher().decrypt(blob, associatedData = id.encodeToByteArray())
		} catch (e: CancellationException) {
			throw e
		} catch (e: Throwable) {
			throw UnreadableEntryException(id)
		}
	}

	override suspend fun destroy(id: String) = storage.delete(entryName(id))

	companion object {
		private const val SALT = "vault.salt"
		private const val CHECK = "vault.check"
		private const val ITERATIONS = "vault.iterations"
		private val checkAad = "vault-check".encodeToByteArray()

		suspend fun open(
			storage: BlobStorage,
			passphrase: String,
			iterations: Int = 600_000,
		): PassphraseKeyVault {
			val provider = CryptographyProvider.Default
			val salt = storage.read(SALT)
				?: CryptographyRandom.nextBytes(16).also { storage.write(SALT, it) }
			val check = storage.read(CHECK)
			val count = if (check == null) {
				storage.write(ITERATIONS, iterations.toString().encodeToByteArray())
				iterations
			}
			else {
				storage.read(ITERATIONS)?.decodeToString()?.toIntOrNull() ?: iterations
			}
			val raw = withContext(Dispatchers.Default) {
				provider.get(PBKDF2).secretDerivation(
					digest = SHA256, iterations = count, outputSize = 256.bits, salt = salt,
				).deriveSecretToByteArray(passphrase.encodeToByteArray())
			}
			val wrappingKey = provider.get(AES.GCM).keyDecoder()
				.decodeFromByteArray(AES.Key.Format.RAW, raw)

			// A stored check value tells us whether the passphrase is right.
			val cipher = wrappingKey.cipher()
			if (check == null) {
				storage.write(CHECK, cipher.encrypt("ok".encodeToByteArray(), associatedData = checkAad))
			} else {
				try {
					cipher.decrypt(check, associatedData = checkAad)
				} catch (e: CancellationException) {
					throw e
				} catch (e: Throwable) {
					throw WrongPassphraseException()
				}
			}
			return PassphraseKeyVault(storage, wrappingKey)
		}

		suspend fun exists(storage: BlobStorage): Boolean {
			return storage.read(CHECK) != null
		}
	}
}