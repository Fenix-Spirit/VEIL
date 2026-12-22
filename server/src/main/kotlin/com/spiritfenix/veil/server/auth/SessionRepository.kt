package com.spiritfenix.veil.server.auth

import java.time.Instant
import kotlin.uuid.Uuid

interface SessionRepository {
	/**
	 * Creates a new session.
	 */
	suspend fun create(session: Session)

	/**
	 * Returns null only when no session has that hash.
	 * A session that exists but has expired, revoked or rotated must still be returned, and the caller decides what that means, using the clock.
	 */
	suspend fun findByAccessHash(hash: String): Session?

	/**
	 * Revokes a session.
	 *
	 * Returns true if the session was revoked, false if that session didn't exist or was already revoked.
	 */
	suspend fun revoke(sessionId: Uuid, now: Instant): Boolean

	/**
	 * Rotates a session.
	 *
	 * Returns true if the session was rotated, false if that session didn't exist or was already rotated/revoked.
	 */
	suspend fun rotate(oldSessionId: Uuid, next: Session, now: Instant): Boolean

	/**
	 * Returns null only when no session has that hash.
	 * A session that exists but has expired, revoked or rotated must still be returned, and the caller decides what that means, using the clock.
	 */
	suspend fun findByRefreshHash(hash: String): Session?

	/**
	 * Revokes all sessions in a family.
	 *
	 * Returns the number of sessions revoked.
	 */
	suspend fun revokeFamily(familyId: Uuid, now: Instant): Int

	/**
	 * Deletes every session whose refresh token has expired, whatever its state.
	 *
	 * Returns the number of sessions deleted.
	 */
	suspend fun deleteExpired(now: Instant): Int
}