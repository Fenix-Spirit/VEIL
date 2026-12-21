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
	val familyId: Uuid = id,
	val revokedAt: Instant? = null,
	val rotatedAt: Instant? = null
){
	override fun toString(): String {
		return "Session(id=$id, accessExpiresAt=$accessExpiresAt, refreshExpiresAt=$refreshExpiresAt, createdAt=$createdAt, revokedAt=$revokedAt, rotatedAt=$rotatedAt)"
	}

	fun isAccessValid(now: Instant): Boolean {
		if (revokedAt != null || rotatedAt != null) return false
		return now.isBefore(accessExpiresAt)
	}

	fun isRefreshValid(now: Instant): Boolean {
		if (revokedAt != null || rotatedAt != null) return false
		return now.isBefore(refreshExpiresAt)
	}
}