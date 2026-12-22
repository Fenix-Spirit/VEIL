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

	override suspend fun rotate(oldSessionId: Uuid, next: Session, now: Instant): Boolean = mutex.withLock {
		val session = sessions[oldSessionId]
		if (session != null && session.revokedAt == null && session.rotatedAt == null) {
			sessions[oldSessionId] = session.copy(rotatedAt = now)
			sessions[next.id] = next
			true
		}
		else false
	}

	override suspend fun findByRefreshHash(hash: String): Session? = mutex.withLock {
		sessions.values.find { it.refreshTokenHash == hash }
	}

	override suspend fun revokeFamily(familyId: Uuid, now: Instant): Int = mutex.withLock{
		val activeSessions = sessions.values.filter { it.familyId == familyId && it.revokedAt == null }
		activeSessions.forEach { session -> sessions[session.id] = session.copy(revokedAt = now) }
		activeSessions.size
	}

	override suspend fun deleteExpired(now: Instant): Int = mutex.withLock {
		val expired = sessions.values.filter { !now.isBefore(it.refreshExpiresAt) }
		expired.forEach { session -> sessions.remove(session.id) }
		expired.size
	}
}