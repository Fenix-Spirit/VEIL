package com.spiritfenix.veil.server.auth

import com.spiritfenix.veil.protocol.restdtos.auth.AuthResponse
import kotlin.uuid.Uuid

fun authResponse(user: User, tokens: IssuedTokens): AuthResponse {
	return AuthResponse(
		handleFromUsername(user.username),
		tokens.deviceId.toString(),
		tokens.accessToken,
		tokens.refreshToken,
		tokens.expiresInSeconds
	)
}