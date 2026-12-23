package com.spiritfenix.veil.crypto

sealed class RatchetError(message: String) : Exception(message) {
	class Replay(val counter: Int) : RatchetError("Replay or old counter: $counter")
	class Gap(val expected: Int, val got: Int) : RatchetError("Gap: expected $expected, got $got")
	class TooFarAhead(val counter: Int) : RatchetError("Too far ahead: $counter")
}

class HashRatchet(initialChainKey: ByteArray, private val kdf: Kdf = HkdfSha256) {
	private var chainKey = initialChainKey.copyOf()
	var counter = 0
		private set

	/** Returns this step's message key, then advances the chain. */
	suspend fun next(): ByteArray {
		val messageKey = kdf.derive(chainKey, "msg")
		val nextChain = kdf.derive(chainKey, "chain")
		chainKey.fill(0) // best effort only: no guarantee on JVM/Wasm
		chainKey = nextChain
		counter++
		return messageKey
	}

	/** Receiver side: only the expected counter is accepted. */
	suspend fun keyFor(received: Int): ByteArray {
		if (received < counter) throw RatchetError.Replay(received)
		if (received > counter) throw RatchetError.Gap(counter, received)
		return next()
	}

	fun snapshot() = SendingState(chainKey.copyOf(), counter)
	companion object {
		fun restore(state: SendingState, kdf: Kdf = HkdfSha256): HashRatchet {
			val ratchet = HashRatchet(state.chainKey, kdf)
			ratchet.counter = state.counter
			return ratchet
		}
	}
}