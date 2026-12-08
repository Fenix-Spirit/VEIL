package com.spiritfenix.veil.protocol.restdtos.keys

import kotlinx.serialization.Serializable

@Serializable
data class SignedPrekey(
	val id: Int,
	val publicKey: String,
	val signature: String
)