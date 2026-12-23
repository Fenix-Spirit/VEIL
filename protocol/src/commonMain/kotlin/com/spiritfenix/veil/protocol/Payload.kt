package com.spiritfenix.veil.protocol

import kotlinx.serialization.Serializable


/**
 * What the recipient needs to answer the handshake. Sent until the first reply arrives.
 * @param ik identityKey
 * @param sk signingKey
 * @param sig signature
 * @param ek ephemeralKey
 * @param spk signedPrekey
 * @param opk oneTimePrekey
 */
@Serializable
data class SessionStart(
	val ik: String,
	val sk: String,
	val sig: String,
	val ek: String,
	val spk: Int,
	val opk: Int? = null,
)

/**
 * @param n message number
 * @param suite identifier of encryption methods used. Validated by client, not protocol or crypto
 */
@Serializable
data class PayloadHeader(
	val n: Int,
	val suite: Int,
	val start: SessionStart? = null,
	val v: Int = MESSAGE_FORMAT_VERSION
)

/**
 * @param hdr payload header
 * @param ct ciphertext
 */
@Serializable
data class Payload(val hdr: PayloadHeader, val ct: String)