package com.spiritfenix.veil.crypto

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.XDH

class KeyPair(val publicKey: ByteArray, val privateKey: ByteArray) {
	override fun toString(): String = "KeyPair(publicKey=${publicKey.size} bytes)"
}

interface KeyAgreement {
	suspend fun generateKeyPair(): KeyPair

	/** Both sides get the same secret from their own private key and the other's public key. */
	suspend fun agree(privateKey: ByteArray, publicKey: ByteArray): ByteArray
}

object X25519KeyAgreement: KeyAgreement {
	private val provider = CryptographyProvider.Default.get(XDH)

	override suspend fun generateKeyPair(): KeyPair {
		val pair = provider.keyPairGenerator(XDH.Curve.X25519).generateKey()
		return KeyPair(
			pair.publicKey.encodeToByteArray(XDH.PublicKey.Format.RAW),
			pair.privateKey.encodeToByteArray(XDH.PrivateKey.Format.RAW)
		)
	}

	override suspend fun agree(privateKey: ByteArray, publicKey: ByteArray): ByteArray {
		val privateKey = provider.privateKeyDecoder(XDH.Curve.X25519).decodeFromByteArray(XDH.PrivateKey.Format.RAW, privateKey)
		val publicKey = provider.publicKeyDecoder(XDH.Curve.X25519).decodeFromByteArray(XDH.PublicKey.Format.RAW, publicKey)
		return privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(publicKey)
	}
}