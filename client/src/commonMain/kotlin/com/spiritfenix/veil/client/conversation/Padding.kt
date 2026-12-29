package com.spiritfenix.veil.client.conversation

private const val LENGTH_BYTES = 4
private val BUCKETS = listOf(1024, 4096, 16384)
internal const val MAX_PLAINTEXT_BYTES = 16384 - LENGTH_BYTES

internal class InvalidPadding : Exception("Invalid padding")

internal fun pad(message: ByteArray): ByteArray {
	require(message.size <= MAX_PLAINTEXT_BYTES)
	val bucket = BUCKETS.first { it >= message.size + LENGTH_BYTES }
	val padded = ByteArray(bucket)
	for (i in 0 until LENGTH_BYTES) padded[i] = (message.size shr (24 - 8 * i)).toByte()
	message.copyInto(padded, LENGTH_BYTES)
	return padded
}
internal fun unpad(padded: ByteArray): ByteArray {
	if (padded.size !in BUCKETS) throw InvalidPadding()
	var length = 0
	for (i in 0 until LENGTH_BYTES) length = (length shl 8) or (padded[i].toInt() and 0xFF)
	if (length > padded.size - LENGTH_BYTES || length < 0) throw InvalidPadding()
	return padded.copyOfRange(LENGTH_BYTES, length + LENGTH_BYTES)
}