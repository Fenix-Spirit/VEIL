package com.spiritfenix.veil.protocol.restdtos.keys

import kotlinx.serialization.Serializable

@Serializable
data class KeyBundle(
	val identitySigningKey: String,
	val identityAgreementKey: String,
	val identityAgreementSignature: String,
	val signedPrekey: SignedPrekey,
	val oneTimePrekeys: List<OneTimePrekey>,
	val suite: Int
)