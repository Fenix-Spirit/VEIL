package com.spiritfenix.veil.crypto

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Channel(val label: String) { MESSAGES("messages"), EPHEMERAL("ephemeral") }

class EncryptedMessage(val counter: Int, val ciphertext: ByteArray)

class Session private constructor(
	private val suite: CipherSuite,
	private val sending: Map<Channel, HashRatchet>,
	private val receiving: Map<Channel, ReceivingRatchet>,
) {
	private val mutex = Mutex()

	suspend fun encrypt(channel: Channel, plaintext: ByteArray, associatedData: ByteArray): EncryptedMessage = mutex.withLock {
		val ratchet = sending.getValue(channel)
		val n = ratchet.counter
		val key = ratchet.next()
		val ciphertext = suite.aead.seal(key, plaintext, associatedData)
		return EncryptedMessage(n, ciphertext)
	}

	suspend fun decrypt(channel: Channel, message: EncryptedMessage, associatedData: ByteArray): ByteArray = mutex.withLock {
		val ratchet = receiving.getValue(channel)
		val plaintext = ratchet.receive(message.counter) { key ->
			suite.aead.open(key, message.ciphertext, associatedData)
		}
		return plaintext
	}

	suspend fun snapshot(): SessionState = mutex.withLock {
		SessionState(
			sending = sending.mapValues { it.value.snapshot() },
			receiving = receiving.mapValues { it.value.snapshot() },
		)
	}
	companion object {
		suspend fun create(suite: CipherSuite, secret: ByteArray, isInitiator: Boolean): Session {
			val mine = if (isInitiator) "initiator" else "responder"
			val theirs = if (isInitiator) "responder" else "initiator"
			val sending = Channel.entries.associateWith { channel ->
				HashRatchet(suite.kdf.derive(secret, "veil-$mine-${channel.label}"), kdf = suite.kdf)
			}
			val receiving = Channel.entries.associateWith { channel ->
				ReceivingRatchet(suite.kdf.derive(secret, "veil-$theirs-${channel.label}"), kdf = suite.kdf)
			}
			return Session(suite, sending, receiving)
		}
		fun restore(suite: CipherSuite, state: SessionState): Session {
			val sending = state.sending.mapValues { HashRatchet.restore(it.value, suite.kdf) }
			val receiving = state.receiving.mapValues { ReceivingRatchet.restore(it.value, kdf = suite.kdf) }
			return Session(suite, sending, receiving)
		}
	}
}