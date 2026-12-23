package com.spiritfenix.veil.crypto

import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.HKDF
import dev.whyoleg.cryptography.algorithms.SHA256

sealed class RatchetError(message: String) : Exception(message) {
	class Replay(val counter: Int) : RatchetError("Replay or old counter: $counter")
	class Gap(val expected: Int, val got: Int) : RatchetError("Gap: expected $expected, got $got")
	class TooFarAhead(val counter: Int) : RatchetError("Too far ahead: $counter")
}
internal suspend fun derive(input: ByteArray, info: String): ByteArray =
	CryptographyProvider.Default.get(HKDF).secretDerivation(
		digest = SHA256,
		outputSize = 256.bits,
		salt = ByteArray(32),
		info = info.encodeToByteArray(),
	).deriveSecretToByteArray(input)

class HashRatchet(initialChainKey: ByteArray) {
	private var chainKey = initialChainKey.copyOf()
	var counter = 0
		private set

	/** Returns this step's message key, then advances the chain. */
	suspend fun next(): ByteArray {
		val messageKey = derive(chainKey, "msg")
		val nextChain = derive(chainKey, "chain")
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
}