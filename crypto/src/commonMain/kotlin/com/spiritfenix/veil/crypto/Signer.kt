package com.spiritfenix.veil.crypto

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.EdDSA
import kotlin.coroutines.cancellation.CancellationException

interface Signer {
	suspend fun generateKeyPair(): KeyPair
	suspend fun sign(privateKey: ByteArray, message: ByteArray): ByteArray

	/** False for anything invalid, including keys and signatures that make no sense. Never throws for those. */
	suspend fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean
}

object Ed25519Signer : Signer {
	private val provider = CryptographyProvider.Default.get(EdDSA)
	override suspend fun generateKeyPair(): KeyPair {
		val pair = provider.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
		return KeyPair(pair.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW), pair.privateKey.encodeToByteArray(EdDSA.PrivateKey.Format.RAW))
	}

	override suspend fun sign(privateKey: ByteArray, message: ByteArray): ByteArray {
		val key = provider.privateKeyDecoder(EdDSA.Curve.Ed25519).decodeFromByteArray(EdDSA.PrivateKey.Format.RAW, privateKey)
		return key.signatureGenerator().generateSignature(message)
	}

	override suspend fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
		return try {
			val key = provider.publicKeyDecoder(EdDSA.Curve.Ed25519).decodeFromByteArray(EdDSA.PublicKey.Format.RAW, publicKey)
			key.signatureVerifier().tryVerifySignature(message, signature)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Throwable) {
			false
		}
	}
}