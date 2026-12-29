package com.spiritfenix.veil.client.keys

import com.spiritfenix.veil.client.toBase64
import com.spiritfenix.veil.crypto.CipherSuite
import com.spiritfenix.veil.crypto.Handshake
import com.spiritfenix.veil.crypto.KeyPair
import com.spiritfenix.veil.crypto.KeyRole
import com.spiritfenix.veil.protocol.restdtos.keys.KeyBundle
import com.spiritfenix.veil.protocol.restdtos.keys.OneTimePrekey
import com.spiritfenix.veil.protocol.restdtos.keys.SignedPrekey

internal class OwnKeys(
	val suiteId: Int,
	val signing: KeyPair,
	val agreement: KeyPair,
	val agreementSignature: ByteArray,
	val signedPrekeyId: Int,
	val signedPrekey: KeyPair,
	val signedPrekeySignature: ByteArray,
	val oneTimePrekeys: Map<Int, KeyPair>,
	val nextPrekeyId: Int
) {
	fun toKeyBundle(): KeyBundle {
		return KeyBundle(
			identitySigningKey = signing.publicKey.toBase64(),
			identityAgreementKey = agreement.publicKey.toBase64(),
			identityAgreementSignature = agreementSignature.toBase64(),
			signedPrekey = SignedPrekey(signedPrekeyId, signedPrekey.publicKey.toBase64(), signedPrekeySignature.toBase64()),
			oneTimePrekeys = oneTimePrekeys.map { (id, keyPair) ->
				OneTimePrekey(id, keyPair.publicKey.toBase64())
			},
			suite = suiteId
		)
	}

	fun withoutOneTimePrekey(id: Int): OwnKeys {
		return OwnKeys(
			suiteId = suiteId,
			signing = signing,
			agreement = agreement,
			agreementSignature = agreementSignature,
			signedPrekeyId = signedPrekeyId,
			signedPrekey = signedPrekey,
			signedPrekeySignature = signedPrekeySignature,
			oneTimePrekeys = oneTimePrekeys - id,
			nextPrekeyId = nextPrekeyId
		)
	}

	fun withMorePrekeys(added: Map<Int, KeyPair>): OwnKeys {
		return OwnKeys(
			suiteId = suiteId,
			signing = signing,
			agreement = agreement,
			agreementSignature = agreementSignature,
			signedPrekeyId = signedPrekeyId,
			signedPrekey = signedPrekey,
			signedPrekeySignature = signedPrekeySignature,
			oneTimePrekeys = oneTimePrekeys + added,
			nextPrekeyId = nextPrekeyId + added.size
		)
	}

	companion object {
		suspend fun generate(suite: CipherSuite, oneTimePrekeyCount: Int = 100): OwnKeys {
			val signing = suite.signer.generateKeyPair()
			val agreement = suite.agreement.generateKeyPair()
			val signedPrekey = suite.agreement.generateKeyPair()
			val oneTimePrekeys = (1..oneTimePrekeyCount).associateWith { suite.agreement.generateKeyPair() }
			return OwnKeys(
				suiteId = suite.id,
				signing = signing,
				agreement = agreement,
				agreementSignature = Handshake(suite).signKey(signing.privateKey, KeyRole.IDENTITY_AGREEMENT, agreement.publicKey),
				signedPrekeyId = 1,
				signedPrekey = signedPrekey,
				signedPrekeySignature = Handshake(suite).signKey(signing.privateKey, KeyRole.SIGNED_PREKEY, signedPrekey.publicKey),
				oneTimePrekeys = oneTimePrekeys,
				nextPrekeyId = oneTimePrekeyCount + 1
			)
		}
	}
}