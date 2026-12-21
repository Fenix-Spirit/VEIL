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

	suspend fun rotate(old: Session): IssuedTokens? {
		val accessToken = newToken()
		val refreshToken = newToken()
		val time = Instant.now(clock)
		val session = Session(
			id = Uuid.random(),
			userId = old.userId,
			deviceId = old.deviceId,
			accessTokenHash = tokenHash(accessToken),
			refreshTokenHash = tokenHash(refreshToken),
			accessExpiresAt = time + config.accessTtl,
			refreshExpiresAt = time + config.refreshTtl,
			createdAt = time,
			familyId = old.familyId,
		)
		if (sessions.rotate(old.id, session, time)) {
			return IssuedTokens(accessToken, refreshToken, config.accessTtl.seconds, old.deviceId)
		}
		return null
	}
}