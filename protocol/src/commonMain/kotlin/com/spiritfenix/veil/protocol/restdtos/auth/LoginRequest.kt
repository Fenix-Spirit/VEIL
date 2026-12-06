package com.spiritfenix.veil.protocol.restdtos.auth

import kotlinx.serialization.Serializable

@Serializable
data class LoginRequest (
	val username: String,
	val password: String,
	val deviceId: String? = null
) {
	override fun toString(): String {
		return "LoginRequest(deviceId=$deviceId)"
	}
}