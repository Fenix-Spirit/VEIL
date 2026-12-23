package com.spiritfenix.veil.crypto

import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.HKDF
import dev.whyoleg.cryptography.algorithms.SHA256

interface Kdf {
	/** Returns 32 bytes. A different [info] gives an unrelated key. */
	suspend fun derive(input: ByteArray, info: String): ByteArray
}

object HkdfSha256: Kdf {
	private val provider = CryptographyProvider.Default.get(HKDF)
	override suspend fun derive(input: ByteArray, info: String): ByteArray {
    	return provider.secretDerivation(
			digest = SHA256,
			outputSize = 256.bits,
			salt = ByteArray(32),
			info = info.encodeToByteArray(),
		).deriveSecretToByteArray(input)
	}
}