package com.spiritfenix.veil.server.auth

import java.time.Clock
import java.time.Instant
import kotlin.uuid.Uuid

class SessionIssuer(
	private val sessions: SessionRepository,
	private val config: AuthConfig,
	private val clock: Clock) {
	suspend fun issue(user: User, deviceId: Uuid): IssuedTokens{
		val accessToken = newToken()
		val refreshToken = newToken()
		val time = Instant.now(clock)
		val session = Session(
			Uuid.random(),
			user.uuid,
			deviceId,
			tokenHash(accessToken),
			tokenHash(refreshToken),
			time + config.accessTtl,
			time + config.refreshTtl,
			time
		)
		sessions.create(session)
		return IssuedTokens(accessToken, refreshToken, config.accessTtl.seconds, deviceId)
	}
}