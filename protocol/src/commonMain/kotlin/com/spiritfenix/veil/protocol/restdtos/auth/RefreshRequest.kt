package com.spiritfenix.veil.protocol.restdtos.auth

import kotlinx.serialization.Serializable

@Serializable
data class RefreshRequest (
	val refreshToken: String
) {
	override fun toString(): String {
		return "RefreshRequest()"
	}
}