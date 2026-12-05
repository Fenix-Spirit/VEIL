package com.spiritfenix.veil.protocol

import kotlinx.serialization.Serializable

/**
 * @param n message number
 * @param suite identifier of encryption methods used. Validated by client, not protocol or crypto
 * @param ik identityKey
 * @param ek ephemeralKey
 * @param spk signedPrekey
 * @param opk oneTimePrekey
 */
@Serializable
data class PayloadHeader(
	val n: Int,
	val suite: Int,
	val ik: String? = null,
	val ek: String? = null,
	val spk: Int? = null,
	val opk: Int? = null,
	val v: Int = MESSAGE_FORMAT_VERSION
)

/**
 * @param hdr payload header
 * @param ct ciphertext
 */
@Serializable
data class Payload(val hdr: PayloadHeader, val ct: String)