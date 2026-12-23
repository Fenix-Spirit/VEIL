package com.spiritfenix.veil.crypto

import kotlin.coroutines.cancellation.CancellationException

class HandshakeFailed : Exception("Handshake failed")

enum class KeyRole(val label: String) {
	IDENTITY_AGREEMENT("veil-identity-agreement"),
	SIGNED_PREKEY("veil-signed-prekey"),
}

class PublicIdentity(
	val signingKey: ByteArray,
	val agreementKey: ByteArray,
	val agreementSignature: ByteArray,
)

class PrekeyBundle(
	val identitySigningKey: ByteArray,
	val identityAgreementKey: ByteArray,
	val identityAgreementSignature: ByteArray,
	val signedPrekey: ByteArray,
	val signedPrekeySignature: ByteArray,
	val oneTimePrekey: ByteArray?,
)

class StartedHandshake(val secret: ByteArray, val ephemeralKey: ByteArray)

class Handshake(private val suite: CipherSuite) {
	private suspend fun checkSignature(signingKey: ByteArray, role: KeyRole, publicKey: ByteArray, signature: ByteArray) {
		val message = role.label.encodeToByteArray() + publicKey
		if (!suite.signer.verify(signingKey, message, signature)) throw HandshakeFailed()
	}
	private suspend fun deriveSecret(rows: ByteArray): ByteArray =
		suite.kdf.derive(rows, "veil-handshake-${suite.id}")

	suspend fun signKey(signingPrivateKey: ByteArray, role: KeyRole, publicKey: ByteArray): ByteArray {
		return suite.signer.sign(signingPrivateKey, role.label.encodeToByteArray() + publicKey)
	}

	suspend fun start(myIdentity: KeyPair, theirs: PrekeyBundle): StartedHandshake {
		try {
			checkSignature(theirs.identitySigningKey, KeyRole.IDENTITY_AGREEMENT, theirs.identityAgreementKey, theirs.identityAgreementSignature)
			checkSignature(theirs.identitySigningKey, KeyRole.SIGNED_PREKEY, theirs.signedPrekey, theirs.signedPrekeySignature)

			val ephemeral = suite.agreement.generateKeyPair()
			val row1 = suite.agreement.agree(myIdentity.privateKey, theirs.signedPrekey)
			val row2 = suite.agreement.agree(ephemeral.privateKey, theirs.identityAgreementKey)
			val row3 = suite.agreement.agree(ephemeral.privateKey, theirs.signedPrekey)
			val row4 = theirs.oneTimePrekey?.let { suite.agreement.agree(ephemeral.privateKey, it) } ?: ByteArray(0)
			return StartedHandshake(deriveSecret(row1 + row2 + row3 + row4), ephemeral.publicKey)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Throwable) {
			throw HandshakeFailed()
		}
	}

	suspend fun answer(
		myIdentity: KeyPair,
		mySignedPrekey: KeyPair,
		myOneTimePrekey: KeyPair?,
		theirs: PublicIdentity,
		theirEphemeralKey: ByteArray,
	): ByteArray {
		try {
			checkSignature(theirs.signingKey, KeyRole.IDENTITY_AGREEMENT, theirs.agreementKey, theirs.agreementSignature)
			val row1 = suite.agreement.agree(mySignedPrekey.privateKey, theirs.agreementKey)
			val row2 = suite.agreement.agree(myIdentity.privateKey, theirEphemeralKey)
			val row3 = suite.agreement.agree(mySignedPrekey.privateKey, theirEphemeralKey)
			val row4 = myOneTimePrekey?.let { suite.agreement.agree(myOneTimePrekey.privateKey, theirEphemeralKey) } ?: ByteArray(0)
			return deriveSecret(row1 + row2 + row3 + row4)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Throwable) {
			throw HandshakeFailed()
		}
	}
}