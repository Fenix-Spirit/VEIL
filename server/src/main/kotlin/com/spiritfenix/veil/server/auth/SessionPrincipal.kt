package com.spiritfenix.veil.server.auth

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