package com.spiritfenix.veil.crypto

class ReceivingRatchet(initialChainKey: ByteArray, private val maxSkip: Int = 1000, private val kdf: Kdf = HkdfSha256) {
	private var chainKey = initialChainKey.copyOf()
	private var expected = 0
	private val skipped = LinkedHashMap<Int, ByteArray>()

	suspend fun <T> receive(counter: Int, decrypt: suspend (messageKey: ByteArray) -> T): T {
		skipped[counter]?.let { key ->
			val result = decrypt(key)
			skipped.remove(counter)
			return result
		}
		if (counter < expected) {
			throw RatchetError.Replay(counter)
		}
		if (counter - expected > maxSkip) {
			throw RatchetError.TooFarAhead(counter)
		}

		var chain = chainKey
		val newlySkipped = mutableMapOf<Int, ByteArray>()
		for (i in expected until counter) {
			newlySkipped[i] = kdf.derive(chain, "msg")
			chain = kdf.derive(chain, "chain")
		}
		val messageKey = kdf.derive(chain,"msg")
		val nextChain = kdf.derive(chain,"chain")

		val result = decrypt(messageKey)
		chainKey = nextChain
		expected = counter + 1
		skipped.putAll(newlySkipped)
		while (skipped.size > maxSkip) {
			skipped.remove(skipped.keys.first())
		}
		return result
	}

	fun snapshot() = ReceivingState(chainKey.copyOf(), expected, skipped.mapValues { it.value.copyOf() })
	companion object {
		fun restore(state: ReceivingState, maxSkip: Int = 1000, kdf: Kdf = HkdfSha256): ReceivingRatchet {
			val ratchet = ReceivingRatchet(state.chainKey, maxSkip, kdf)
			ratchet.expected = state.expected
			ratchet.skipped.putAll(state.skipped.mapValues { it.value.copyOf() })
			return ratchet
		}
	}
}