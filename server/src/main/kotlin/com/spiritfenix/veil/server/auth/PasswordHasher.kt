package com.spiritfenix.veil.server.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64

interface PasswordHasher {
	suspend fun hash(password: String): String
	suspend fun verify(password: String, stored: String) : Boolean
}

class Argon2PasswordHasher(
	private val memoryKiB: Int,
	private val iterations: Int,
	private val parallelism: Int
): PasswordHasher {
	private val saltGenerator = SecureRandom()
	override suspend fun hash(password: String): String {
		return withContext(Dispatchers.Default){
			val salt = ByteArray(16)
			saltGenerator.nextBytes(salt)
			val hash = derive(password, salt, memoryKiB, iterations, parallelism)
			val noPad = Base64.withPadding(Base64.PaddingOption.ABSENT)
			return@withContext $$"$argon2id$v=$${Argon2Parameters.ARGON2_VERSION_13}$m=$$memoryKiB,t=$$iterations,p=$$parallelism$$${noPad.encode(salt)}$$${noPad.encode(hash)}"
		}
	}

	override suspend fun verify(password: String, stored: String): Boolean {
		return try {
			withContext(Dispatchers.Default){
				val parts = stored.split('$')
				if (parts.size != 6 || parts[0].isNotEmpty() || parts[1] != "argon2id") return@withContext false
				if (parts[2] != "v=${Argon2Parameters.ARGON2_VERSION_13}") return@withContext false

				val parameters = parts[3].split(',')
				if (parameters.size != 3 || !parameters[0].startsWith("m=") ||
					!parameters[1].startsWith("t=") || !parameters[2].startsWith("p=")
				) return@withContext false

				val storedMemoryKiB = parameters[0].removePrefix("m=").toIntOrNull() ?: return@withContext false
				val storedIterations = parameters[1].removePrefix("t=").toIntOrNull() ?: return@withContext false
				val storedParallelism = parameters[2].removePrefix("p=").toIntOrNull() ?: return@withContext false
				if (storedMemoryKiB !in 1..512000 || storedIterations !in 1..10 || storedParallelism !in 1..16 ||
					storedMemoryKiB < 8L * storedParallelism
				) return@withContext false

				val noPad = Base64.withPadding(Base64.PaddingOption.ABSENT)
				val salt = noPad.decode(parts[4])
				val expectedHash = noPad.decode(parts[5])
				if (salt.size < 8 || expectedHash.size != 32) return@withContext false

				MessageDigest.isEqual(
					derive(password, salt, storedMemoryKiB, storedIterations, storedParallelism),
					expectedHash
				)
			}
		} catch (_: IllegalArgumentException) {
			false
		}
	}

	private fun derive(password: String, salt: ByteArray, memoryKiB: Int, iterations: Int, parallelism: Int): ByteArray {
		val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
			.withVersion(Argon2Parameters.ARGON2_VERSION_13)
			.withSalt(salt)
			.withMemoryAsKB(memoryKiB)
			.withIterations(iterations)
			.withParallelism(parallelism)
			.build()
		val generator = Argon2BytesGenerator()
		generator.init(params)
		val out = ByteArray(32)
		generator.generateBytes(password.encodeToByteArray(), out)
		return out
	}
}

/**
 * these values come from OWASP minimum
 */
fun productionPasswordHasher(): PasswordHasher = Argon2PasswordHasher(19456,2,1)