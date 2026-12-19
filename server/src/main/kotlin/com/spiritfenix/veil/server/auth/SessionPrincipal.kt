package com.spiritfenix.veil.server.auth

import java.time.Clock
import java.time.Instant
import kotlin.uuid.Uuid

data class SessionPrincipal(
	val userId: Uuid,
	val sessionId: Uuid,
	val deviceId: Uuid
) {
	override fun toString(): String {
		return "SessionPrincipal()"
	}
}

suspend fun principalForToken(sessions: SessionRepository, clock: Clock, token: String): SessionPrincipal? {
	val session = sessions.findByAccessHash(tokenHash(token))
	return if (session != null && session.isAccessValid(Instant.now(clock))) {
		SessionPrincipal(session.userId, session.id, session.deviceId)
	}
	else{
		null
	}
}