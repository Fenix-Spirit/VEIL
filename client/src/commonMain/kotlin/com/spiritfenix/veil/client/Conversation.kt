package com.spiritfenix.veil.client

import com.spiritfenix.veil.crypto.Channel
import com.spiritfenix.veil.crypto.CipherSuite
import com.spiritfenix.veil.crypto.CipherSuites
import com.spiritfenix.veil.crypto.DecryptionFailed
import com.spiritfenix.veil.crypto.EncryptedMessage
import com.spiritfenix.veil.crypto.Handshake
import com.spiritfenix.veil.crypto.HandshakeFailed
import com.spiritfenix.veil.crypto.PrekeyBundle
import com.spiritfenix.veil.crypto.PublicIdentity
import com.spiritfenix.veil.crypto.Session
import com.spiritfenix.veil.crypto.SessionState
import com.spiritfenix.veil.protocol.MESSAGE_FORMAT_VERSION
import com.spiritfenix.veil.protocol.Payload
import com.spiritfenix.veil.protocol.PayloadHeader
import com.spiritfenix.veil.protocol.SessionStart
import com.spiritfenix.veil.protocol.restdtos.keys.FetchedKeyBundle

internal class UnsupportedMessage : Exception("Needs a newer version of the app")

internal class Conversation private constructor(
	private val suite: CipherSuite,
	private val session: Session,
	val identities: String,
	private var start: SessionStart?,
	val usedPrekeyId: Int?,
	val startedByMe: Boolean,
) {
	val contactIdentity: String
		get() {
			val identities = identities.split("|")
			return if (startedByMe)
				identities[2] + "|" + identities[3]
			else
				identities[0] + "|" + identities[1]
		}

	private fun associatedData(suiteId: Int, start: SessionStart?): ByteArray =
		listOf(identities, MESSAGE_FORMAT_VERSION, suiteId, start?.ik, start?.sk, start?.sig, start?.ek, start?.spk, start?.opk)
			.joinToString("|").encodeToByteArray()

	suspend fun encrypt(plaintext: ByteArray, ephemeral: Boolean = false): Payload {
		val channel = if (ephemeral) Channel.EPHEMERAL else Channel.MESSAGES
		val sessionStart = this.start
		val message = session.encrypt(channel, pad(plaintext), associatedData(suite.id, sessionStart))
		return Payload(
			PayloadHeader(n = message.counter, suite = suite.id, start = sessionStart),
			ct = message.ciphertext.toBase64(),
		)
	}
	suspend fun decrypt(payload: Payload, ephemeral: Boolean = false): ByteArray {
		val channel = if (ephemeral) Channel.EPHEMERAL else Channel.MESSAGES
		if (payload.hdr.v != MESSAGE_FORMAT_VERSION || payload.hdr.suite != suite.id) throw UnsupportedMessage()
		val ciphertext = try {
			payload.ct.base64ToBytes()
		} catch (e: IllegalArgumentException) {
			throw DecryptionFailed()
		}
		val message = session.decrypt(channel, EncryptedMessage(payload.hdr.n, ciphertext), associatedData(payload.hdr.suite, payload.hdr.start))
		start = null
		return unpad(message)
	}

	suspend fun toSaved(): SavedConversation {
		val state = session.snapshot()
		return SavedConversation(
			suiteId = suite.id,
			identities = identities,
			start = start,
			sending = state.sending.mapValues { it.value.toSaved() },
			receiving = state.receiving.mapValues { it.value.toSaved() },
			usedPrekeyId = usedPrekeyId,
			startedByMe = startedByMe
		)
	}

	companion object {
		fun restore(saved: SavedConversation): Conversation {
			check(saved.v == CONVERSATION_FORMAT_VERSION) { "Unsupported conversation format: ${saved.v}" }
			val suite = CipherSuites.byId(saved.suiteId) ?: throw UnsupportedMessage()
			val state = SessionState(
				sending = saved.sending.mapValues { it.value.toState() },
				receiving = saved.receiving.mapValues { it.value.toState() },
			)
			return Conversation(suite, Session.restore(suite, state), saved.identities, saved.start, saved.usedPrekeyId, saved.startedByMe)
		}

		private fun identities(initiatorSigning: String, initiatorAgreement: String, responderSigning: String, responderAgreement: String) =
			listOf(initiatorSigning, initiatorAgreement, responderSigning, responderAgreement).joinToString("|")

		suspend fun start(mine: OwnKeys, theirs: FetchedKeyBundle): Conversation {
			val suite = CipherSuites.byId(theirs.suite) ?: throw UnsupportedMessage()
			val bundle = try {
				PrekeyBundle(
					identitySigningKey = theirs.identitySigningKey.base64ToBytes(),
					identityAgreementKey = theirs.identityAgreementKey.base64ToBytes(),
					identityAgreementSignature = theirs.identityAgreementSignature.base64ToBytes(),
					signedPrekey = theirs.signedPrekey.publicKey.base64ToBytes(),
					signedPrekeySignature = theirs.signedPrekey.signature.base64ToBytes(),
					oneTimePrekey = theirs.oneTimePrekey?.publicKey?.base64ToBytes(),
				)
			} catch (e: IllegalArgumentException) {
				throw HandshakeFailed()
			}
			val handshake = Handshake(suite).start(mine.agreement, bundle)
			val start = SessionStart(
				ik = mine.agreement.publicKey.toBase64(),
				sk = mine.signing.publicKey.toBase64(),
				sig = mine.agreementSignature.toBase64(),
				ek = handshake.ephemeralKey.toBase64(),
				spk = theirs.signedPrekey.id,
				opk = theirs.oneTimePrekey?.id,
			)
			val identities = identities(start.sk, start.ik, theirs.identitySigningKey, theirs.identityAgreementKey)
			return Conversation(suite, Session.create(suite, handshake.secret, isInitiator = true), identities, start, null, true)
		}

		suspend fun answer(mine: OwnKeys, header: PayloadHeader): Conversation {
			if (header.v != MESSAGE_FORMAT_VERSION) throw UnsupportedMessage()
			val suite = CipherSuites.byId(header.suite) ?: throw UnsupportedMessage()
			val start = header.start ?: throw HandshakeFailed()
			if (start.spk != mine.signedPrekeyId) throw HandshakeFailed()
			val oneTimePrekey = start.opk?.let { id -> mine.oneTimePrekeys[id] ?: throw HandshakeFailed() }
			val ephemeralKey: ByteArray
			val sender = try {
				ephemeralKey = start.ek.base64ToBytes()
				PublicIdentity(
					start.sk.base64ToBytes(),
					start.ik.base64ToBytes(),
					start.sig.base64ToBytes(),
				)
			} catch (e: IllegalArgumentException) {
				throw HandshakeFailed()
			}
			val secret = Handshake(suite).answer(mine.agreement, mine.signedPrekey, oneTimePrekey, sender, ephemeralKey)
			return Conversation(
				suite,
				Session.create(suite, secret, isInitiator = false),
				identities(start.sk, start.ik, mine.signing.publicKey.toBase64(), mine.agreement.publicKey.toBase64()),
				null,
				start.opk,
				false
			)
		}
	}
}