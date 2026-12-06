package com.spiritfenix.veil.protocol.restdtos.auth

import kotlinx.serialization.Serializable

/**
 * @param handle
 * @param deviceId
 * @param accessToken
 * @param refreshToken
 * @param expiresInSeconds seconds until access token gets invalidated
 */
@Serializable
data class AuthResponse(
	val handle: String,
	val deviceId: String,
	val accessToken: String,
	val refreshToken: String,
	val expiresInSeconds: Long
) {
	override fun toString(): String {
		return "AuthResponse(handle=$handle, deviceId=$deviceId, expiresInSeconds=$expiresInSeconds)"
	}
}