package com.spiritfenix.veil.server.auth

import java.time.Instant
import kotlin.uuid.Uuid

data class Session(
	val id: Uuid,
	val userId: Uuid,
	val deviceId: Uuid,
	val accessTokenHash: String,
	val refreshTokenHash: String,
	val accessExpiresAt: Instant,
	val refreshExpiresAt: Instant,
	val createdAt: Instant,
	val revokedAt: Instant? = null,
){
	override fun toString(): String {
		return "Session(id=$id, accessExpiresAt=$accessExpiresAt, refreshExpiresAt=$refreshExpiresAt, createdAt=$createdAt, revokedAt=$revokedAt)"
	}

	fun isAccessValid(now: Instant): Boolean {
		if (revokedAt != null) return false
		return now.isBefore(accessExpiresAt)
	}

	fun isRefreshValid(now: Instant): Boolean {
		if (revokedAt != null) return false
		return now.isBefore(refreshExpiresAt)
	}
}