package com.spiritfenix.veil.protocol.restdtos.keys

import kotlinx.serialization.Serializable

@Serializable
data class SignedPrekey(
	val id: String,
	val publicKey: Int,
	val signature: String
)