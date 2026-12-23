package com.spiritfenix.veil.crypto

import dev.whyoleg.cryptography.algorithms.EdDSA

class CipherSuite(
	val id: Int,
	val agreement: KeyAgreement,
	val signer: Signer,
	val aead: Aead,
	val kdf: Kdf,
)

object CipherSuites {
	private val suites = listOf(
		CipherSuite(1, X25519KeyAgreement, Ed25519Signer, AesGcmAead, HkdfSha256),
	)
	fun byId(id: Int): CipherSuite? = suites.firstOrNull { it.id == id }
}