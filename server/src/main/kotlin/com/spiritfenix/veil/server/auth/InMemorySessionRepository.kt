package com.spiritfenix.veil.server.auth

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import kotlin.uuid.Uuid

/**
 * this should be used ONLY for development, NOT FOR PRODUCTION
 */
class InMemorySessionRepository: SessionRepository {
	private val mutex = Mutex()
	private val sessions = mutableMapOf<Uuid, Session>()
	override suspend fun create(session: Session) {
		mutex.withLock {
			sessions[session.id] = session
		}
	}

	override suspend fun findByAccessHash(hash: String): Session? = mutex.withLock {
			sessions.values.find { it.accessTokenHash == hash }
		}

	override suspend fun revoke(sessionId: Uuid, now: Instant): Boolean = mutex.withLock {
		val session = sessions[sessionId]
		if (session != null && session.revokedAt == null) {
			sessions[sessionId] = session.copy(revokedAt = now)
			true
		}
		else false
	}
}