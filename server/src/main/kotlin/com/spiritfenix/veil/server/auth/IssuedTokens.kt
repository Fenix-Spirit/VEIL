package com.spiritfenix.veil.server.auth

import kotlin.uuid.Uuid

data class IssuedTokens(
	val accessToken: String,
	val refreshToken: String,
	val expiresInSeconds: Long,
	val deviceId: Uuid
) {
	override fun toString(): String {
		return "IssuedTokens(expiresInSeconds=$expiresInSeconds, deviceId=$deviceId)"
	}
}