package com.spiritfenix.veil.protocol.restdtos.keys

import kotlinx.serialization.Serializable

/**
 * @param handle The handle of the user
 * @param identitySigningKey
 * @param identityAgreementKey
 * @param identityAgreementSignature
 * @param signedPrekey
 * @param oneTimePrekey only deliver 1, delete after use
 * @param suite
 */
@Serializable
data class FetchedKeyBundle(
	val handle: String,
	val identitySigningKey: String,
	val identityAgreementKey: String,
	val identityAgreementSignature: String,
	val signedPrekey: SignedPrekey,
	val oneTimePrekey: OneTimePrekey? = null,
	val suite: Int
)